package ru.itis.kirillakhmetov.lecturenotesgenerator.job

import org.springframework.stereotype.Repository
import java.util.UUID

@Repository
class InMemoryJobRepository : JobRepository {
    private val jobs = mutableMapOf<UUID, LectureJob>()

    @Synchronized
    override fun save(job: LectureJob) {
        jobs[job.id] = job
    }

    @Synchronized
    override fun findAll(): List<LectureJob> = jobs.values.toList()
}
