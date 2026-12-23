package ru.itis.kirillakhmetov.lecturenotesgenerator.media

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Component
import ru.itis.kirillakhmetov.lecturenotesgenerator.cloud.CloudProperties
import software.amazon.awssdk.services.s3.S3Client
import software.amazon.awssdk.services.s3.model.MultipartUpload
import software.amazon.awssdk.services.s3.model.ObjectIdentifier
import software.amazon.awssdk.services.s3.model.S3Exception
import java.time.Instant
import java.util.UUID

@Component
@Profile("cloud")
@ConditionalOnProperty(name = ["app.mode"], havingValue = "worker")
class TemporaryJobFiles(
    private val s3: S3Client,
    properties: CloudProperties,
) {
    private val bucket = properties.storage.bucket

    fun clean(jobId: UUID, stopAt: Instant): Boolean {
        val prefix = "tmp/$jobId/"
        while (Instant.now() < stopAt) {
            val uploads = s3.listMultipartUploads { it.bucket(bucket).prefix(prefix).maxUploads(20) }
            for (upload in uploads.uploads()) {
                if (Instant.now() >= stopAt) return false
                abortUpload(upload)
            }

            if (Instant.now() >= stopAt) return false
            val objects = s3.listObjectsV2 { it.bucket(bucket).prefix(prefix) }
            if (uploads.uploads().isEmpty() && objects.contents().isEmpty()) return true
            if (objects.contents().isNotEmpty()) {
                if (Instant.now() >= stopAt) return false
                val keys = objects.contents().map { ObjectIdentifier.builder().key(it.key()).build() }
                val deleted = s3.deleteObjects {
                    it.bucket(bucket).delete { request -> request.objects(keys).quiet(true) }
                }
                check(deleted.errors().isEmpty()) { "Object Storage failed to delete some temporary objects" }
            }
        }
        return false
    }

    private fun abortUpload(upload: MultipartUpload) {
        try {
            s3.abortMultipartUpload { it.bucket(bucket).key(upload.key()).uploadId(upload.uploadId()) }
        } catch (error: S3Exception) {
            if (error.awsErrorDetails()?.errorCode() != "NoSuchUpload") throw error
        }
    }
}
