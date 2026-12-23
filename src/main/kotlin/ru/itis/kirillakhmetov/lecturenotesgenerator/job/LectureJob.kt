package ru.itis.kirillakhmetov.lecturenotesgenerator.job

import java.time.Instant
import java.util.UUID

data class LectureJob(
    val id: UUID,
    val createdAt: Instant,
    val title: String,
    val videoUrl: String,
    val deadlineAt: Instant,
    val readyAt: Instant = createdAt,
    val status: JobStatus = JobStatus.QUEUED,
    val stage: JobStage = JobStage.VALIDATE_AND_DOWNLOAD,
    val version: Long = 1,
    val revision: Long = 0,
    val attempts: Int = 0,
    val leaseUntil: Instant? = null,
    val dispatchAt: Instant? = createdAt,
    val audioPositionSeconds: Long? = null,
    val recognitionPositionSeconds: Long? = null,
    val summaryOffsetBytes: Long? = null,
    val operationId: String? = null,
    val pdfKey: String? = null,
    val errorMessage: String? = null,
    val finishedAt: Instant? = null,
    val cleanupPending: Boolean = false,
)

enum class JobStatus(val label: String) {
    QUEUED("В очереди"),
    PROCESSING("В обработке"),
    SUCCEEDED("Успешно завершено"),
    FAILED("Ошибка");

    val isTerminal: Boolean
        get() = this == SUCCEEDED || this == FAILED
}

enum class JobStage {
    VALIDATE_AND_DOWNLOAD,
    EXTRACT_AUDIO,
    START_RECOGNITION,
    POLL_RECOGNITION,
    SUMMARIZE,
    RENDER_PDF,
}
