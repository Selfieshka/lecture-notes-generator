package ru.itis.kirillakhmetov.lecturenotesgenerator.job

import org.slf4j.LoggerFactory
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Service
import ru.itis.kirillakhmetov.lecturenotesgenerator.media.TemporaryJobFiles
import java.time.Duration
import java.time.Instant
import java.util.UUID

@Service
@Profile("cloud")
@ConditionalOnProperty(name = ["app.mode"], havingValue = "worker")
class JobCleanup(private val repository: JobRepository, private val files: TemporaryJobFiles) {
    private val logger = LoggerFactory.getLogger(javaClass)

    fun recover(stopAt: Instant) {
        if (Instant.now() >= stopAt) return
        for (id in repository.findPendingCleanup(Instant.now(), limit = 20)) {
            if (Instant.now() >= stopAt) break
            cleanIfDue(id, stopAt)
        }
    }

    fun cleanIfDue(id: UUID, stopAt: Instant) {
        if (Instant.now() >= stopAt) return
        try {
            val claimed = repository.change(id) { job ->
                val now = Instant.now()
                val isDue = job.leaseUntil == null || job.leaseUntil <= now
                if (job.status.isTerminal && job.cleanupPending && isDue) {
                    job.copy(leaseUntil = stopAt.plusSeconds(60))
                } else {
                    null
                }
            } ?: return

            var cleaned = false
            try {
                cleaned = files.clean(id, stopAt)
            } finally {
                repository.change(id) { job ->
                    if (job.revision == claimed.revision) {
                        job.copy(cleanupPending = !cleaned, leaseUntil = null)
                    } else {
                        null
                    }
                }
                if (!cleaned && claimed.finishedAt?.plus(Duration.ofDays(1))?.let { it <= Instant.now() } == true) {
                    logger.error("Temporary files for job {} are still pending after the cleanup deadline", id)
                }
            }
        } catch (error: RuntimeException) {
            logger.warn("Cleanup for job {} will be retried ({})", id, error.javaClass.simpleName)
        }
    }
}
