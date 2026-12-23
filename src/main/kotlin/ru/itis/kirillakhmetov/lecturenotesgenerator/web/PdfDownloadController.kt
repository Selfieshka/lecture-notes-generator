package ru.itis.kirillakhmetov.lecturenotesgenerator.web

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.context.annotation.Profile
import org.springframework.http.CacheControl
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RestController
import ru.itis.kirillakhmetov.lecturenotesgenerator.cloud.CloudProperties
import ru.itis.kirillakhmetov.lecturenotesgenerator.job.JobRepository
import ru.itis.kirillakhmetov.lecturenotesgenerator.job.JobStatus
import software.amazon.awssdk.services.s3.presigner.S3Presigner
import java.time.Duration
import java.util.UUID

@RestController
@Profile("cloud")
@ConditionalOnProperty(name = ["app.mode"], havingValue = "web", matchIfMissing = true)
class PdfDownloadController(
    private val jobs: JobRepository,
    private val presigner: S3Presigner,
    properties: CloudProperties,
) {
    private val bucket = properties.storage.bucket

    @GetMapping("/jobs/{id}/pdf")
    fun download(@PathVariable("id") id: UUID): ResponseEntity<Void> {
        val job = jobs.findById(id)
        val pdfKey = job?.pdfKey
        if (job?.status != JobStatus.SUCCEEDED || pdfKey.isNullOrBlank()) {
            return ResponseEntity.notFound().build()
        }

        val url = presigner.presignGetObject {
            it.signatureDuration(Duration.ofMinutes(5)).getObjectRequest { request ->
                request.bucket(bucket).key(pdfKey)
                    .responseContentDisposition("attachment; filename=\"lecture-$id.pdf\"")
            }
        }.url().toURI()

        return ResponseEntity.status(HttpStatus.FOUND).location(url).cacheControl(CacheControl.noStore()).build()
    }
}
