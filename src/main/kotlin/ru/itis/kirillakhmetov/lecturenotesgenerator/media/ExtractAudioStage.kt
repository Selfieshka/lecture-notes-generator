package ru.itis.kirillakhmetov.lecturenotesgenerator.media

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Component
import ru.itis.kirillakhmetov.lecturenotesgenerator.job.JobStage
import ru.itis.kirillakhmetov.lecturenotesgenerator.job.JobStageHandler
import ru.itis.kirillakhmetov.lecturenotesgenerator.job.LectureJob
import ru.itis.kirillakhmetov.lecturenotesgenerator.job.StageOutcome
import software.amazon.awssdk.core.exception.SdkException
import tools.jackson.databind.ObjectMapper
import java.io.IOException
import java.net.SocketTimeoutException
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration
import java.time.Instant
import java.util.concurrent.TimeUnit

@Component
@Profile("cloud")
@ConditionalOnProperty(name = ["app.mode"], havingValue = "worker")
class ExtractAudioStage(private val storage: MediaStorage, private val json: ObjectMapper) : JobStageHandler {
    override val stage = JobStage.EXTRACT_AUDIO

    override fun handle(job: LectureJob): StageOutcome {
        val stopAt = minOf(job.deadlineAt, Instant.now().plusSeconds(240))
        val position = job.audioPositionSeconds ?: 0L
        return try {
            val url = storage.videoReadUrl(job.id)
            val duration = audioDuration(url, stopAt)
            val audio = Files.createTempFile("lecture-audio-", ".ogg")
            try {
                encode(url, position, audio, stopAt)
                storage.putAudio(job.id, position, audio)
            } finally {
                Files.deleteIfExists(audio)
            }

            val nextPosition = position + PART_SECONDS
            if (nextPosition < duration) {
                StageOutcome.Continue(JobStage.EXTRACT_AUDIO, audioPositionSeconds = nextPosition)
            } else {
                StageOutcome.Continue(JobStage.START_RECOGNITION)
            }
        } catch (error: InvalidVideo) {
            StageOutcome.Failure(error.message ?: "Не удалось прочитать аудиодорожку видео")
        } catch (_: IOException) {
            StageOutcome.Retry("Не удалось извлечь аудиодорожку из видео")
        } catch (_: SdkException) {
            StageOutcome.Retry("Не удалось сохранить аудио в хранилище")
        }
    }

    private fun audioDuration(url: String, stopAt: Instant): Double {
        val output = Files.createTempFile("lecture-probe-", ".json")
        try {
            runProcess(
                listOf(
                    "ffprobe", "-v", "error", "-rw_timeout", READ_TIMEOUT, "-f", "mov",
                    "-select_streams", "a:0", "-show_entries", "stream=duration,start_time:format=duration,start_time",
                    "-of", "json", url,
                ),
                stopAt,
                ProcessBuilder.Redirect.to(output.toFile()),
            )
            val info = Files.newInputStream(output).use { json.readTree(it) }
            val stream = info.path("streams").path(0)
            if (stream.isMissingNode) throw InvalidVideo("В видео нет аудиодорожки")

            val format = info.path("format")
            val streamDuration = stream.path("duration").asString("").toDoubleOrNull()
            val streamStart = stream.path("start_time").asString("").toDoubleOrNull() ?: 0.0
            val formatStart = format.path("start_time").asString("").toDoubleOrNull() ?: 0.0
            val duration = streamDuration?.plus(streamStart - formatStart)
                ?: format.path("duration").asString("").toDoubleOrNull()
            return duration?.takeIf { it.isFinite() && it > 0 }
                ?: throw InvalidVideo("Не удалось определить длительность аудиодорожки")
        } finally {
            Files.deleteIfExists(output)
        }
    }

    private fun encode(url: String, position: Long, audio: Path, stopAt: Instant) {
        runProcess(
            listOf(
                "ffmpeg", "-nostdin", "-v", "error", "-y", "-xerror", "-abort_on", "empty_output",
                "-rw_timeout", READ_TIMEOUT, "-ss", position.toString(), "-f", "mov", "-i", url,
                "-map", "0:a:0", "-t", PART_SECONDS.toString(), "-ac", "1", "-ar", "16000",
                "-c:a", "libopus", "-b:a", "32k", "-f", "ogg", audio.toString(),
            ),
            stopAt,
        )
    }

    private fun runProcess(
        command: List<String>,
        stopAt: Instant,
        output: ProcessBuilder.Redirect = ProcessBuilder.Redirect.DISCARD,
    ) {
        val timeLeft = Duration.between(Instant.now(), stopAt).toMillis()
        if (timeLeft <= 0) throw SocketTimeoutException("Audio processing timed out")
        val process = ProcessBuilder(command)
            .redirectOutput(output)
            .redirectError(ProcessBuilder.Redirect.DISCARD)
            .start()
        try {
            if (!process.waitFor(timeLeft, TimeUnit.MILLISECONDS)) {
                throw SocketTimeoutException("Audio processing timed out")
            }
            if (process.exitValue() != 0) throw IOException("Media command failed")
        } catch (error: InterruptedException) {
            Thread.currentThread().interrupt()
            throw IOException("Audio processing interrupted", error)
        } finally {
            if (process.isAlive) process.destroyForcibly()
        }
    }

    private companion object {
        const val PART_SECONDS = 30 * 60L
        const val READ_TIMEOUT = "15000000"
    }
}
