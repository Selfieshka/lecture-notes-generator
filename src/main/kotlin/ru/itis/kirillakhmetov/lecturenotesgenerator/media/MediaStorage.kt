package ru.itis.kirillakhmetov.lecturenotesgenerator.media

import org.slf4j.LoggerFactory
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Component
import ru.itis.kirillakhmetov.lecturenotesgenerator.cloud.CloudProperties
import software.amazon.awssdk.core.exception.SdkException
import software.amazon.awssdk.core.sync.RequestBody
import software.amazon.awssdk.services.s3.S3Client
import software.amazon.awssdk.services.s3.model.CompletedPart
import software.amazon.awssdk.services.s3.presigner.S3Presigner
import java.io.EOFException
import java.io.InputStream
import java.net.SocketTimeoutException
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration
import java.time.Instant
import java.util.UUID

internal const val AUDIO_PART_SECONDS = 30 * 60L

@Component
@Profile("cloud")
@ConditionalOnProperty(name = ["app.mode"], havingValue = "worker")
class MediaStorage(
    private val s3: S3Client,
    private val presigner: S3Presigner,
    properties: CloudProperties,
) {
    private val logger = LoggerFactory.getLogger(javaClass)
    private val bucket = properties.storage.bucket
    private val endpoint = properties.storage.endpoint.toString().trimEnd('/')

    fun putVideo(id: UUID, source: InputStream, size: Long, stopAt: Instant) {
        val key = "tmp/$id/video.mp4"
        val uploadId = s3.createMultipartUpload { it.bucket(bucket).key(key).contentType("video/mp4") }.uploadId()
        var completed = false
        try {
            val parts = mutableListOf<CompletedPart>()
            val buffer = ByteArray(minOf(size, PART_BYTES.toLong()).toInt())
            var remaining = size
            while (remaining > 0) {
                val count = minOf(remaining, buffer.size.toLong()).toInt()
                var offset = 0
                while (offset < count) {
                    if (Instant.now() >= stopAt) throw SocketTimeoutException("Video transfer timed out")
                    val read = source.read(buffer, offset, count - offset)
                    if (read < 0) throw EOFException("Disk video ended before its reported size")
                    offset += read
                }

                val number = parts.size + 1
                val body = RequestBody.fromContentProvider({ buffer.inputStream(0, count) }, count.toLong(), "video/mp4")
                val part = s3.uploadPart(
                    { it.bucket(bucket).key(key).uploadId(uploadId).partNumber(number) },
                    body,
                )
                parts += CompletedPart.builder().partNumber(number).eTag(part.eTag()).build()
                remaining -= count
            }
            if (Instant.now() >= stopAt) throw SocketTimeoutException("Video transfer timed out")
            if (source.read() != -1) throw EOFException("Disk video changed during download")
            s3.completeMultipartUpload {
                it.bucket(bucket).key(key).uploadId(uploadId).multipartUpload { upload -> upload.parts(parts) }
            }
            completed = true
        } finally {
            if (!completed) {
                try {
                    s3.abortMultipartUpload { it.bucket(bucket).key(key).uploadId(uploadId) }
                } catch (_: SdkException) {
                    logger.warn("Could not abort the video upload for job {}", id)
                }
            }
        }
    }

    fun videoReadUrl(id: UUID): String = presigner.presignGetObject {
        it.signatureDuration(Duration.ofMinutes(5))
            .getObjectRequest { request -> request.bucket(bucket).key("tmp/$id/video.mp4") }
    }.url().toExternalForm()

    fun putAudio(id: UUID, position: Long, file: Path) {
        s3.putObject({ it.bucket(bucket).key(audioKey(id, position)).contentType("audio/ogg") }, RequestBody.fromFile(file))
    }

    fun audioUri(id: UUID, position: Long): String =
        "$endpoint/$bucket/${audioKey(id, position)}"

    fun putTranscriptPart(id: UUID, position: Long, text: String) {
        s3.putObject(
            { it.bucket(bucket).key(transcriptPartKey(id, position)).contentType("text/plain; charset=utf-8") },
            RequestBody.fromString(text),
        )
    }

    fun assembleTranscript(id: UUID, lastPosition: Long, stopAt: Instant): Boolean {
        val file = Files.createTempFile("lecture-transcript-", ".txt")
        try {
            var hasText = false
            Files.newOutputStream(file).buffered().use { output ->
                for (position in 0L..lastPosition step AUDIO_PART_SECONDS) {
                    if (Instant.now() >= stopAt) throw SocketTimeoutException("Transcript assembly timed out")
                    s3.getObject { it.bucket(bucket).key(transcriptPartKey(id, position)) }.use { part ->
                        if (part.response().contentLength() > 0) {
                            if (hasText) output.write("\n\n".toByteArray())
                            part.transferTo(output)
                            hasText = true
                        }
                    }
                }
            }

            if (hasText) {
                s3.putObject(
                    { it.bucket(bucket).key("tmp/$id/transcript.txt").contentType("text/plain; charset=utf-8") },
                    RequestBody.fromFile(file),
                )
            }
            return hasText
        } finally {
            Files.deleteIfExists(file)
        }
    }

    private fun audioKey(id: UUID, position: Long): String =
        "tmp/$id/audio/${position.toString().padStart(10, '0')}.ogg"

    private fun transcriptPartKey(id: UUID, position: Long): String =
        "tmp/$id/transcript/${position.toString().padStart(10, '0')}.txt"

    private companion object {
        const val PART_BYTES = 16 * 1024 * 1024
    }
}
