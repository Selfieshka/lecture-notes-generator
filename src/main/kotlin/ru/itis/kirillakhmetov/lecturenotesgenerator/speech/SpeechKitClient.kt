package ru.itis.kirillakhmetov.lecturenotesgenerator.speech

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Component
import ru.itis.kirillakhmetov.lecturenotesgenerator.cloud.CloudProperties
import tech.ydb.auth.AuthIdentity
import tools.jackson.core.JacksonException
import tools.jackson.databind.JsonNode
import tools.jackson.databind.ObjectMapper
import java.io.IOException
import java.io.InputStream
import java.net.URI
import java.net.URLEncoder
import javax.net.ssl.HttpsURLConnection

internal class SpeechKitFailure(message: String) : RuntimeException(message)

@Component
@Profile("cloud")
@ConditionalOnProperty(name = ["app.mode"], havingValue = "worker")
class SpeechKitClient(
    private val iam: AuthIdentity,
    private val json: ObjectMapper,
    properties: CloudProperties,
) {
    private val folderId = properties.requireFolderId()

    fun start(audioUri: String): String {
        val request = mapOf(
            "uri" to audioUri,
            "recognitionModel" to mapOf(
                "model" to "general",
                "audioFormat" to mapOf("containerAudio" to mapOf("containerAudioType" to "OGG_OPUS")),
                "textNormalization" to mapOf(
                    "textNormalization" to "TEXT_NORMALIZATION_ENABLED",
                    "literatureText" to true,
                ),
                "languageRestriction" to mapOf("restrictionType" to "WHITELIST", "languageCode" to listOf("auto")),
            ),
        )
        val operation = call("$STT/recognizeFileAsync", json.writeValueAsBytes(request), ::readObject)
        checkError(operation)
        return operation.path("id").asString("").takeIf { it.isNotBlank() }
            ?: throw IOException("SpeechKit did not return an operation ID")
    }

    /** Returns null while the operation is still running. */
    fun result(operationId: String): String? {
        val id = URLEncoder.encode(operationId, Charsets.UTF_8)
        val operation = call("https://operation.api.cloud.yandex.net/operations/$id", read = ::readObject)
        checkError(operation)
        if (operation.path("id").asString("") != operationId) throw IOException("Unexpected SpeechKit operation")
        if (!operation.path("done").asBoolean(false)) return null

        return call("$STT/getRecognition?operation_id=$id", read = ::readTranscript)
    }

    private fun readObject(source: InputStream): JsonNode =
        json.readTree(source)?.takeIf { it.isObject } ?: throw IOException("Invalid SpeechKit response")

    private fun readTranscript(source: InputStream): String {
        val fragments = sortedMapOf<Long, String>()
        var receivedResult = false
        json.readerFor(JsonNode::class.java).readValues<JsonNode>(source).use { entries ->
            while (entries.hasNextValue()) {
                val entry = entries.nextValue()
                checkError(entry)
                val result = entry.path("result")
                if (!result.isObject) continue
                receivedResult = true

                val final = alternativeText(result.path("final"))
                if (final.isNotEmpty()) {
                    val index = result.path("audioCursors").path("finalIndex").asLong(0L)
                    fragments.putIfAbsent(index, final)
                }
                val refinement = result.path("finalRefinement")
                val normalized = alternativeText(refinement.path("normalizedText"))
                if (normalized.isNotEmpty()) fragments[refinement.path("finalIndex").asLong(0L)] = normalized
            }
        }
        if (!receivedResult) throw IOException("Missing SpeechKit result stream")
        return fragments.values.joinToString(" ")
    }

    private fun alternativeText(update: JsonNode): String =
        update.path("alternatives").path(0).path("text").asString("").trim()

    private fun checkError(response: JsonNode) {
        if (response.path("error").isObject) throw SpeechKitFailure("SpeechKit завершил распознавание с ошибкой")
    }

    private fun <T> call(url: String, payload: ByteArray? = null, read: (InputStream) -> T): T {
        val token = iam.token?.takeIf { it.isNotBlank() }
            ?: throw IOException("IAM token is unavailable")
        val connection = URI.create(url).toURL().openConnection() as HttpsURLConnection
        connection.instanceFollowRedirects = false
        connection.connectTimeout = 5_000
        connection.readTimeout = 20_000
        connection.setRequestProperty("Authorization", "Bearer $token")
        connection.setRequestProperty("x-folder-id", folderId)
        try {
            if (payload != null) {
                connection.requestMethod = "POST"
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json")
                connection.outputStream.use { it.write(payload) }
            }
            when (val status = connection.responseCode) {
                200 -> return connection.inputStream.use(read)
                401, 403 -> throw SpeechKitFailure("Нет доступа к SpeechKit или аудиофайлу")
                404, 410 -> throw SpeechKitFailure(
                    if (payload == null) "Результат распознавания в SpeechKit больше недоступен"
                    else "SpeechKit не нашёл аудиофайл",
                )
                400, 422 -> throw SpeechKitFailure("SpeechKit отклонил запрос распознавания")
                else -> throw IOException("SpeechKit returned HTTP $status")
            }
        } catch (error: JacksonException) {
            throw IOException("Invalid SpeechKit response", error)
        } finally {
            connection.disconnect()
        }
    }

    private companion object {
        const val STT = "https://stt.api.cloud.yandex.net/stt/v3"
    }
}
