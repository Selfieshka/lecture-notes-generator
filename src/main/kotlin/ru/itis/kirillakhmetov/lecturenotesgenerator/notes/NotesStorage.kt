package ru.itis.kirillakhmetov.lecturenotesgenerator.notes

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Component
import ru.itis.kirillakhmetov.lecturenotesgenerator.cloud.CloudProperties
import software.amazon.awssdk.core.sync.RequestBody
import software.amazon.awssdk.services.s3.S3Client
import java.util.UUID

data class TranscriptChunk(val text: String, val nextOffset: Long? = null)

@Component
@Profile("cloud")
@ConditionalOnProperty(name = ["app.mode"], havingValue = "worker")
class NotesStorage(
    private val s3: S3Client,
    properties: CloudProperties,
) {
    private val bucket = properties.storage.bucket

    fun transcriptChunk(id: UUID, offset: Long): TranscriptChunk {
        val bytes = s3.getObject {
            it.bucket(bucket).key("tmp/$id/transcript.txt").range("bytes=$offset-${offset + CHUNK_BYTES}")
        }.use { it.readNBytes(CHUNK_BYTES + 1) }

        if (bytes.size <= CHUNK_BYTES) return TranscriptChunk(bytes.toString(Charsets.UTF_8).trim())

        var end = CHUNK_BYTES
        while ((bytes[end].toInt() and 0xC0) == 0x80) end--
        val prefix = String(bytes, 0, end, Charsets.UTF_8)
        val separator = prefix.indexOfLast { it.isWhitespace() }
        val length = if (separator >= prefix.length * 3 / 4) separator + 1 else prefix.length
        val chunk = prefix.substring(0, length)
        return TranscriptChunk(chunk.trim(), offset + chunk.toByteArray(Charsets.UTF_8).size)
    }

    fun readSummary(id: UUID, offset: Long? = null): String =
        s3.getObjectAsBytes { it.bucket(bucket).key(summaryKey(id, offset)) }.asUtf8String()

    fun putSummary(id: UUID, text: String, offset: Long?) {
        s3.putObject(
            { it.bucket(bucket).key(summaryKey(id, offset)).contentType("text/plain; charset=utf-8") },
            RequestBody.fromString(text),
        )
    }

    fun putPdf(id: UUID, pdf: ByteArray): String {
        val key = "pdf/$id.pdf"
        s3.putObject({ it.bucket(bucket).key(key).contentType("application/pdf") }, RequestBody.fromBytes(pdf))
        return key
    }

    private fun summaryKey(id: UUID, offset: Long?): String =
        if (offset == null) "tmp/$id/summary.txt" else "tmp/$id/summary/$offset.txt"

    private companion object {
        const val CHUNK_BYTES = 16 * 1024
    }
}
