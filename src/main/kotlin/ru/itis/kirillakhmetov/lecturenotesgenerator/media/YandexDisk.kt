package ru.itis.kirillakhmetov.lecturenotesgenerator.media

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Component
import tools.jackson.databind.JsonNode
import tools.jackson.databind.ObjectMapper
import java.io.IOException
import java.io.InputStream
import java.net.URI
import java.net.URLEncoder
import java.util.Locale
import javax.net.ssl.HttpsURLConnection

internal class InvalidVideo(message: String) : RuntimeException(message)

@Component
@Profile("cloud")
@ConditionalOnProperty(name = ["app.mode"], havingValue = "worker")
class YandexDisk(private val json: ObjectMapper) {
    fun copyVideo(publicUrl: String, copy: (InputStream, Long) -> Unit) {
        val url = parseUri(publicUrl.trim())
        if (url == null || url.scheme?.lowercase(Locale.ROOT) !in setOf("https", "http") ||
            url.host?.lowercase(Locale.ROOT) !in DISK_HOSTS || url.userInfo != null || url.path.isNullOrBlank()
        ) {
            throw InvalidVideo("Укажите публичную ссылку на файл Яндекс Диска")
        }

        val key = URLEncoder.encode(url.toString(), Charsets.UTF_8)
        val metadata = requestJson(URI.create("$PUBLIC_RESOURCES?public_key=$key&fields=type,mime_type,size"))
        if (metadata.path("type").asString("") != "file" ||
            metadata.path("mime_type").asString("") != "video/mp4"
        ) {
            throw InvalidVideo("По ссылке должен быть доступен видеофайл в формате MP4")
        }
        val size = metadata.path("size").asLong(-1)
        if (size == 0L) throw InvalidVideo("Видео на Яндекс Диске пустое")
        if (size < 0L) throw IOException("Disk did not provide the video size")

        val download = requestJson(URI.create("$PUBLIC_RESOURCES/download?public_key=$key"))
        val address = parseUri(download.path("href").asString(""))
        if (address?.scheme != "https" || address.host == null || address.userInfo != null) {
            throw IOException("Disk did not provide an HTTPS download URL")
        }
        request(address) { source -> copy(source, size) }
    }

    private fun requestJson(uri: URI): JsonNode = request(uri) { source ->
        json.readTree(source.readNBytes(64 * 1024)) ?: throw IOException("Empty Disk API response")
    }

    private fun <T> request(uri: URI, read: (InputStream) -> T): T {
        val connection = uri.toURL().openConnection() as HttpsURLConnection
        connection.connectTimeout = 5_000
        connection.readTimeout = 15_000
        try {
            when (val status = connection.responseCode) {
                200 -> return connection.inputStream.use(read)
                400 -> throw InvalidVideo("Некорректная публичная ссылка на Яндекс Диск")
                401, 403, 404, 410 -> throw InvalidVideo("Файл на Яндекс Диске удалён или закрыт для публичного доступа")
                else -> throw IOException("Disk returned HTTP " + status)
            }
        } finally {
            connection.disconnect()
        }
    }

    private fun parseUri(value: String): URI? = try {
        URI.create(value)
    } catch (_: IllegalArgumentException) {
        null
    }

    private companion object {
        const val PUBLIC_RESOURCES = "https://cloud-api.yandex.net/v1/disk/public/resources"
        val DISK_HOSTS = setOf("disk.yandex.ru", "disk.yandex.com", "disk.360.yandex.ru", "yadi.sk")
    }
}
