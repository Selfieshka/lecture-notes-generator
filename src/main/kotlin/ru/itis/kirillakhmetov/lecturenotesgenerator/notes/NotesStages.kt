package ru.itis.kirillakhmetov.lecturenotesgenerator.notes

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Component
import ru.itis.kirillakhmetov.lecturenotesgenerator.job.JobStage
import ru.itis.kirillakhmetov.lecturenotesgenerator.job.JobStageHandler
import ru.itis.kirillakhmetov.lecturenotesgenerator.job.LectureJob
import ru.itis.kirillakhmetov.lecturenotesgenerator.job.StageOutcome
import software.amazon.awssdk.core.exception.SdkException
import java.io.IOException

@Component
@Profile("cloud")
@ConditionalOnProperty(name = ["app.mode"], havingValue = "worker")
class SummarizeStage(private val storage: NotesStorage, private val yandexGpt: YandexGptClient) : JobStageHandler {
    override val stage = JobStage.SUMMARIZE

    override fun handle(job: LectureJob): StageOutcome {
        val offset = job.summaryOffsetBytes ?: 0L
        return try {
            val chunk = storage.transcriptChunk(job.id, offset)
            val previous = job.summaryOffsetBytes?.let { storage.readSummary(job.id, it) }
            val summary = if (chunk.text.isBlank()) previous.orEmpty() else yandexGpt.summarize(chunk.text, previous)
            val nextOffset = chunk.nextOffset
            if (nextOffset == null && summary.isBlank()) {
                return StageOutcome.Failure("Расшифровка лекции пуста")
            }

            storage.putSummary(job.id, summary, nextOffset)
            if (nextOffset == null) StageOutcome.Continue(JobStage.RENDER_PDF)
            else StageOutcome.Continue(stage, summaryOffsetBytes = nextOffset)
        } catch (error: NotesGenerationRejected) {
            StageOutcome.Failure(error.message ?: "Не удалось сформировать конспект")
        } catch (_: IOException) {
            StageOutcome.Retry("Не удалось получить конспект от YandexGPT")
        } catch (_: SdkException) {
            StageOutcome.Retry("Не удалось прочитать расшифровку или сохранить конспект")
        }
    }
}

@Component
@Profile("cloud")
@ConditionalOnProperty(name = ["app.mode"], havingValue = "worker")
class RenderPdfStage(private val storage: NotesStorage, private val renderer: LecturePdfRenderer) : JobStageHandler {
    override val stage = JobStage.RENDER_PDF

    override fun handle(job: LectureJob): StageOutcome = try {
        val pdf = renderer.render(job.title, storage.readSummary(job.id))
        StageOutcome.Success(storage.putPdf(job.id, pdf))
    } catch (_: IOException) {
        StageOutcome.Retry("Не удалось сформировать PDF конспекта")
    } catch (_: SdkException) {
        StageOutcome.Retry("Не удалось прочитать конспект или сохранить PDF")
    }
}
