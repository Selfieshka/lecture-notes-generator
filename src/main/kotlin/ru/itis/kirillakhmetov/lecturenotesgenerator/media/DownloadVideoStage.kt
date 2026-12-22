package ru.itis.kirillakhmetov.lecturenotesgenerator.media

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Component
import ru.itis.kirillakhmetov.lecturenotesgenerator.job.JobStage
import ru.itis.kirillakhmetov.lecturenotesgenerator.job.JobStageHandler
import ru.itis.kirillakhmetov.lecturenotesgenerator.job.LectureJob
import ru.itis.kirillakhmetov.lecturenotesgenerator.job.StageOutcome
import software.amazon.awssdk.core.exception.SdkException
import java.io.IOException
import java.time.Instant

@Component
@Profile("cloud")
@ConditionalOnProperty(name = ["app.mode"], havingValue = "worker")
class DownloadVideoStage(private val disk: YandexDisk, private val storage: MediaStorage) : JobStageHandler {
    override val stage = JobStage.VALIDATE_AND_DOWNLOAD

    override fun handle(job: LectureJob): StageOutcome {
        val stopAt = minOf(job.deadlineAt, Instant.now().plusSeconds(210))
        return try {
            disk.copyVideo(job.videoUrl) { source, size -> storage.putVideo(job.id, source, size, stopAt) }
            StageOutcome.Continue(JobStage.EXTRACT_AUDIO)
        } catch (error: InvalidVideo) {
            StageOutcome.Failure(error.message ?: "Не удалось проверить видео на Яндекс Диске")
        } catch (_: IOException) {
            StageOutcome.Retry("Не удалось скачать видео с Яндекс Диска")
        } catch (_: SdkException) {
            StageOutcome.Retry("Не удалось сохранить видео в хранилище")
        }
    }
}
