package ru.itis.kirillakhmetov.lecturenotesgenerator.job

import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Repository
import java.time.Instant
import java.util.UUID

@Repository
@Profile("!cloud")
class InMemoryJobRepository : JobRepository {
    private val jobs = mutableMapOf<UUID, LectureJob>()

    @Synchronized
    override fun save(job: LectureJob) {
        jobs[job.id] = job
    }

    @Synchronized
    override fun findAll(): List<LectureJob> = jobs.values.toList()

    @Synchronized
    override fun findById(id: UUID): LectureJob? = jobs[id]

    @Synchronized
    override fun findRecoverable(now: Instant, limit: Int): List<UUID> =
        jobs.values.asSequence()
            .filter { job ->
                !job.status.isTerminal && (
                    job.deadlineAt <= now ||
                        job.leaseUntil?.let { it <= now } == true ||
                        job.dispatchAt?.let { it <= now } == true
                    )
            }
            .sortedBy { it.deadlineAt }
            .take(limit)
            .map { it.id }
            .toList()

    @Synchronized
    override fun findPendingCleanup(now: Instant, limit: Int): List<UUID> =
        jobs.values.asSequence()
            .filter { it.status.isTerminal && it.cleanupPending && (it.leaseUntil == null || it.leaseUntil <= now) }
            .sortedBy { it.finishedAt }
            .take(limit)
            .map { it.id }
            .toList()

    @Synchronized
    override fun replace(job: LectureJob, expectedRevision: Long): Boolean {
        if (jobs[job.id]?.revision != expectedRevision) return false

        jobs[job.id] = job
        return true
    }
}
