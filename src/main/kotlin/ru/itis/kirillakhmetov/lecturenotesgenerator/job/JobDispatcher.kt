package ru.itis.kirillakhmetov.lecturenotesgenerator.job

import org.slf4j.LoggerFactory
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Service
import java.time.Duration
import java.time.Instant
import java.util.UUID

data class JobMessage(val jobId: UUID, val stage: JobStage, val version: Long)

fun interface JobPublisher {
    fun send(message: JobMessage, delaySeconds: Int)
}

@Service
@Profile("cloud")
class JobDispatcher(private val repository: JobRepository, private val publisher: JobPublisher) {
    private val logger = LoggerFactory.getLogger(javaClass)

    fun publish(id: UUID) {
        try {
            val reserved = repository.change(id) { job ->
                val now = Instant.now()
                val dispatchAt = job.dispatchAt
                if (job.status.isTerminal || job.deadlineAt <= now || dispatchAt == null || dispatchAt > now) {
                    null
                } else {
                    job.copy(dispatchAt = now.plusSeconds(60))
                }
            } ?: return

            val wait = Duration.between(Instant.now(), reserved.readyAt)
            val delaySeconds = if (wait.isNegative) 0 else (wait.seconds + if (wait.nano == 0) 0 else 1).toInt()
            publisher.send(JobMessage(id, reserved.stage, reserved.version), delaySeconds)
            repository.change(id) { job ->
                if (job.revision == reserved.revision) job.copy(dispatchAt = null) else null
            }
        } catch (error: RuntimeException) {
            logger.warn("Queue dispatch for job {} failed and will be retried ({})", id, error.javaClass.simpleName)
        }
    }
}
