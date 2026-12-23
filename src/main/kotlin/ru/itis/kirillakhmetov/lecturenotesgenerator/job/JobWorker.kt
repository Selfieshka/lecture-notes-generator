package ru.itis.kirillakhmetov.lecturenotesgenerator.job

import org.slf4j.LoggerFactory
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.stereotype.Service
import java.time.Instant

class StageUnavailable(stage: JobStage) : RuntimeException("Stage handler is not available: $stage")

@Service
@ConditionalOnProperty(name = ["app.mode"], havingValue = "worker")
class JobWorker(
    private val repository: JobRepository,
    private val dispatcher: JobDispatcher,
    private val cleanup: JobCleanup,
    handlers: List<JobStageHandler>,
) {
    private val logger = LoggerFactory.getLogger(javaClass)
    private val handlersByStage = handlers.associateBy { it.stage }

    fun process(message: JobMessage) {
        val cleanupStopAt = Instant.now().plusSeconds(250)
        val claimed = repository.change(message.jobId) { job ->
            val now = Instant.now()
            val due = job.leaseUntil?.let { it <= now } ?: true

            when {
                job.status.isTerminal || job.stage != message.stage || job.version != message.version -> null
                job.deadlineAt <= now -> job.expire(now)
                !due -> null
                job.attempts >= MAX_ATTEMPTS -> job.fail(now, job.errorMessage ?: PROCESSING_ERROR)
                message.stage !in handlersByStage -> throw StageUnavailable(message.stage)
                else -> job.copy(
                    status = JobStatus.PROCESSING,
                    attempts = job.attempts + 1,
                    leaseUntil = now.plusSeconds(LEASE_SECONDS),
                    dispatchAt = null,
                )
            }
        } ?: return
        if (claimed.status.isTerminal) {
            cleanup.cleanIfDue(claimed.id, cleanupStopAt)
            return
        }

        logger.info("Started job {} stage {} version {}", claimed.id, claimed.stage, claimed.version)
        val outcome = try {
            handlersByStage.getValue(claimed.stage).handle(claimed)
        } catch (error: RuntimeException) {
            logger.warn("Job {} stage {} failed ({})", claimed.id, claimed.stage, error.javaClass.simpleName)
            StageOutcome.Retry(PROCESSING_ERROR)
        } finally {
            logger.info("Finished job {} stage {} version {}", claimed.id, claimed.stage, claimed.version)
        }

        val updated = repository.change(claimed.id) { job ->
            val now = Instant.now()
            val stillOwnsStage = job.version == claimed.version &&
                job.attempts == claimed.attempts && job.leaseUntil?.let { it > now } == true

            when {
                job.status.isTerminal || !stillOwnsStage -> null
                job.deadlineAt <= now -> job.fail(now, DEADLINE_ERROR)
                else -> job.apply(outcome, now)
            }
        }

        if (updated?.dispatchAt != null) dispatcher.publish(updated.id)
        if (updated?.status?.isTerminal == true) cleanup.cleanIfDue(updated.id, cleanupStopAt)
    }

    fun recover() {
        val startedAt = Instant.now()
        val recoveryStopAt = startedAt.plusSeconds(90)
        for (id in repository.findRecoverable(startedAt, limit = 20)) {
            if (Instant.now() >= recoveryStopAt) break
            repository.change(id) { job ->
                val now = Instant.now()
                when {
                    job.status.isTerminal -> null
                    job.deadlineAt <= now -> job.expire(now)
                    job.leaseUntil?.let { it <= now } != true -> null
                    job.attempts >= MAX_ATTEMPTS -> job.fail(now, job.errorMessage ?: PROCESSING_ERROR)
                    else -> job.copy(leaseUntil = null, dispatchAt = now)
                }
            }
            dispatcher.publish(id)
        }
        cleanup.recover(startedAt.plusSeconds(230))
    }

    private fun LectureJob.apply(outcome: StageOutcome, now: Instant): LectureJob = when (outcome) {
        is StageOutcome.Continue -> schedule(now, outcome.delaySeconds.toLong()).copy(
            stage = outcome.stage,
            attempts = 0,
            operationId = outcome.operationId,
            audioPositionSeconds = outcome.audioPositionSeconds ?: audioPositionSeconds,
            recognitionPositionSeconds = outcome.recognitionPositionSeconds ?: recognitionPositionSeconds,
            summaryOffsetBytes = outcome.summaryOffsetBytes ?: summaryOffsetBytes,
            errorMessage = null,
        )

        is StageOutcome.Retry -> if (attempts >= MAX_ATTEMPTS) {
            fail(now, outcome.message)
        } else {
            schedule(now, 30L * attempts).copy(errorMessage = outcome.message)
        }

        is StageOutcome.Failure -> fail(now, outcome.message)
        is StageOutcome.Success -> finish(now, JobStatus.SUCCEEDED).copy(pdfKey = outcome.pdfKey, errorMessage = null)
    }

    private fun LectureJob.schedule(now: Instant, delaySeconds: Long): LectureJob {
        val nextTime = now.plusSeconds(delaySeconds)
        return copy(
            version = version + 1,
            leaseUntil = null,
            readyAt = nextTime,
            dispatchAt = now.takeIf { nextTime < deadlineAt },
        )
    }

    private fun LectureJob.fail(now: Instant, message: String): LectureJob =
        finish(now, JobStatus.FAILED).copy(errorMessage = message)

    private fun LectureJob.expire(now: Instant): LectureJob =
        fail(now, DEADLINE_ERROR).copy(leaseUntil = leaseUntil?.takeIf { it > now })

    private fun LectureJob.finish(now: Instant, terminalStatus: JobStatus): LectureJob = copy(
        status = terminalStatus,
        finishedAt = now,
        cleanupPending = true,
        leaseUntil = null,
        dispatchAt = null,
    )

    private companion object {
        const val LEASE_SECONDS = 360L
        const val MAX_ATTEMPTS = 3
        const val DEADLINE_ERROR = "Превышено время обработки лекции"
        const val PROCESSING_ERROR = "Не удалось завершить стадию обработки лекции"
    }
}
