package ru.itis.kirillakhmetov.lecturenotesgenerator.job

import org.springframework.stereotype.Service
import ru.itis.kirillakhmetov.lecturenotesgenerator.config.properties.AppProperties
import java.time.Instant
import java.util.UUID

@Service
class JobService(
    private val repository: JobRepository,
    private val dispatcher: JobDispatcher?,
    properties: AppProperties,
) {
    private val processingTimeout = properties.jobProcessingTimeout.also {
        require(!it.isNegative && !it.isZero) { "JOB_PROCESSING_TIMEOUT must be positive" }
    }

    fun create(title: String, videoUrl: String) {
        val createdAt = Instant.now()
        val job = LectureJob(
            id = UUID.randomUUID(),
            createdAt = createdAt,
            title = title,
            videoUrl = videoUrl,
            deadlineAt = createdAt.plus(processingTimeout),
        )
        repository.save(job)
        dispatcher?.publish(job.id)
    }

    fun list(): List<LectureJob> = repository.findAll().sortedByDescending { it.createdAt }
}
