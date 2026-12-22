package ru.itis.kirillakhmetov.lecturenotesgenerator.web

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RestController
import ru.itis.kirillakhmetov.lecturenotesgenerator.job.JobMessage
import ru.itis.kirillakhmetov.lecturenotesgenerator.job.JobStage
import ru.itis.kirillakhmetov.lecturenotesgenerator.job.JobWorker
import ru.itis.kirillakhmetov.lecturenotesgenerator.job.StageUnavailable
import tools.jackson.core.JacksonException
import tools.jackson.databind.JsonNode
import tools.jackson.databind.ObjectMapper
import java.util.UUID

@RestController
@ConditionalOnProperty(name = ["app.mode"], havingValue = "worker")
class WorkerController(private val worker: JobWorker, private val json: ObjectMapper) {
    @PostMapping("/")
    fun receive(@RequestBody envelope: JsonNode): ResponseEntity<Void> {
        val messages = envelope.path("messages")
        if (!messages.isArray || messages.size() != 1) return ResponseEntity.badRequest().build()

        val event = messages.path(0)
        when (event.path("event_metadata").path("event_type").asString("")) {
            QUEUE_EVENT -> {
                val message = parseMessage(event.path("details").path("message").path("body"))
                    ?: return ResponseEntity.badRequest().build()
                try {
                    worker.process(message)
                } catch (_: StageUnavailable) {
                    return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).build()
                }
            }

            TIMER_EVENT -> worker.recover()
            else -> return ResponseEntity.badRequest().build()
        }
        return ResponseEntity.noContent().build()
    }

    private fun parseMessage(body: JsonNode): JobMessage? {
        if (!body.isString) return null
        val message = try {
            json.readTree(body.asString()) ?: return null
        } catch (_: JacksonException) {
            return null
        }
        if (!message.isObject) return null
        val id = message.path("jobId")
        val stage = message.path("stage")
        val version = message.path("version")
        if (!id.isString || !stage.isString || !version.isIntegralNumber || !version.canConvertToLong()) return null

        return try {
            JobMessage(UUID.fromString(id.asString()), JobStage.valueOf(stage.asString()), version.asLong())
                .takeIf { it.version >= 1 }
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    private companion object {
        const val QUEUE_EVENT = "yandex.cloud.events.messagequeue.QueueMessage"
        const val TIMER_EVENT = "yandex.cloud.events.serverless.triggers.TimerMessage"
    }
}
