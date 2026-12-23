package ru.itis.kirillakhmetov.lecturenotesgenerator.job

import java.time.Instant
import java.util.UUID

interface JobRepository {
    fun save(job: LectureJob)
    fun findAll(): List<LectureJob>
    fun findById(id: UUID): LectureJob?
    fun findRecoverable(now: Instant, limit: Int): List<UUID>
    fun findPendingCleanup(now: Instant, limit: Int): List<UUID>
    fun replace(job: LectureJob, expectedRevision: Long): Boolean
}

internal fun JobRepository.change(id: UUID, update: (LectureJob) -> LectureJob?): LectureJob? {
    repeat(8) {
        val current = findById(id) ?: return null
        val updated = update(current)?.copy(revision = current.revision + 1) ?: return null
        if (replace(updated, current.revision)) return updated
    }

    error("Unable to update job $id after concurrent changes")
}
