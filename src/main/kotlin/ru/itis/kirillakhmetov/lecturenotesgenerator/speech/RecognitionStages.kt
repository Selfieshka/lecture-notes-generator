package ru.itis.kirillakhmetov.lecturenotesgenerator.speech

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Component
import ru.itis.kirillakhmetov.lecturenotesgenerator.job.JobStage
import ru.itis.kirillakhmetov.lecturenotesgenerator.job.JobStageHandler
import ru.itis.kirillakhmetov.lecturenotesgenerator.job.LectureJob
import ru.itis.kirillakhmetov.lecturenotesgenerator.job.StageOutcome
import ru.itis.kirillakhmetov.lecturenotesgenerator.media.AUDIO_PART_SECONDS
import ru.itis.kirillakhmetov.lecturenotesgenerator.media.MediaStorage
import software.amazon.awssdk.core.exception.SdkException
import java.io.IOException
import java.time.Instant

private const val POLL_DELAY_SECONDS = 30

@Component
@Profile("cloud")
@ConditionalOnProperty(name = ["app.mode"], havingValue = "worker")
class StartRecognitionStage(private val speechKit: SpeechKitClient, private val storage: MediaStorage) : JobStageHandler {
    override val stage = JobStage.START_RECOGNITION

    override fun handle(job: LectureJob): StageOutcome {
        val position = job.recognitionPositionSeconds ?: 0L
        return try {
            val operationId = speechKit.start(storage.audioUri(job.id, position))
            StageOutcome.Continue(JobStage.POLL_RECOGNITION, delaySeconds = POLL_DELAY_SECONDS, operationId = operationId)
        } catch (error: SpeechKitFailure) {
            StageOutcome.Failure(error.message ?: "Не удалось запустить распознавание речи")
        } catch (_: IOException) {
            StageOutcome.Retry("Не удалось запустить распознавание речи в SpeechKit")
        }
    }
}

@Component
@Profile("cloud")
@ConditionalOnProperty(name = ["app.mode"], havingValue = "worker")
class PollRecognitionStage(private val speechKit: SpeechKitClient, private val storage: MediaStorage) : JobStageHandler {
    override val stage = JobStage.POLL_RECOGNITION

    override fun handle(job: LectureJob): StageOutcome {
        val operationId = job.operationId ?: return StageOutcome.Failure("Не сохранён идентификатор распознавания SpeechKit")
        val stopAt = minOf(job.deadlineAt, Instant.now().plusSeconds(240))
        val position = job.recognitionPositionSeconds ?: 0L
        val lastPosition = job.audioPositionSeconds ?: 0L
        return try {
            val text = speechKit.result(operationId)
                ?: return StageOutcome.Continue(stage, delaySeconds = POLL_DELAY_SECONDS, operationId = operationId)
            storage.putTranscriptPart(job.id, position, text)

            if (position < lastPosition) {
                StageOutcome.Continue(JobStage.START_RECOGNITION, recognitionPositionSeconds = position + AUDIO_PART_SECONDS)
            } else if (storage.assembleTranscript(job.id, lastPosition, stopAt)) {
                StageOutcome.Continue(JobStage.SUMMARIZE)
            } else {
                StageOutcome.Failure("В аудиодорожке не удалось распознать речь")
            }
        } catch (error: SpeechKitFailure) {
            StageOutcome.Failure(error.message ?: "Не удалось распознать речь")
        } catch (_: SdkException) {
            StageOutcome.Retry("Не удалось сохранить расшифровку в хранилище")
        } catch (_: IOException) {
            StageOutcome.Retry("Не удалось получить или собрать расшифровку речи")
        }
    }
}
