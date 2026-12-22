package ru.itis.kirillakhmetov.lecturenotesgenerator.cloud

import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Component
import ru.itis.kirillakhmetov.lecturenotesgenerator.job.JobMessage
import ru.itis.kirillakhmetov.lecturenotesgenerator.job.JobPublisher
import software.amazon.awssdk.services.sqs.SqsClient
import tools.jackson.databind.ObjectMapper

@Component
@Profile("cloud")
class YmqJobPublisher(
    private val sqs: SqsClient,
    private val json: ObjectMapper,
    properties: CloudProperties,
) : JobPublisher {
    private val queueUrl = properties.queue.url

    override fun send(message: JobMessage, delaySeconds: Int) {
        sqs.sendMessage {
            it.queueUrl(queueUrl)
                .messageBody(json.writeValueAsString(message))
                .delaySeconds(delaySeconds)
        }
    }
}
