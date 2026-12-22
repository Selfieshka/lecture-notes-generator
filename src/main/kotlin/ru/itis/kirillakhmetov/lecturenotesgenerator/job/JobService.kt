package ru.itis.kirillakhmetov.lecturenotesgenerator.job

import org.springframework.stereotype.Service
import java.time.Instant
import java.util.UUID

@Service
class JobService(private val repository: JobRepository) {
    fun create(title: String, videoUrl: String) {
        repository.save(
            LectureJob(
                id = UUID.randomUUID(),
                createdAt = Instant.now(),
                title = title,
                videoUrl = videoUrl,
            ),
        )
    }

    fun list(): List<LectureJob> = repository.findAll().sortedByDescending { it.createdAt }
}
