package ru.itis.kirillakhmetov.lecturenotesgenerator.job

import java.time.Instant
import java.util.UUID

data class LectureJob(
    val id: UUID,
    val createdAt: Instant,
    val title: String,
    val videoUrl: String,
    val status: JobStatus = JobStatus.QUEUED,
    val errorMessage: String? = null,
)

enum class JobStatus(val label: String) {
    QUEUED("В очереди"),
    PROCESSING("В обработке"),
    SUCCEEDED("Успешно завершено"),
    FAILED("Ошибка"),
}
