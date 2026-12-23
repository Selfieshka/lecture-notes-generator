package ru.itis.kirillakhmetov.lecturenotesgenerator.cloud

import org.springframework.boot.context.properties.ConfigurationProperties
import java.net.URI

@ConfigurationProperties("app.cloud")
class CloudProperties(
    val region: String,
    val folderId: String,
    val accessKey: String,
    val secretKey: String,
    val storage: Storage,
    val queue: Queue,
    val ydb: Ydb,
) {
    init {
        require(accessKey.isNotBlank()) { "AWS_ACCESS_KEY_ID must be set" }
        require(secretKey.isNotBlank()) { "AWS_SECRET_ACCESS_KEY must be set" }
        require(storage.bucket.isNotBlank()) { "S3_BUCKET must be set" }
        require(queue.url.isNotBlank()) { "YMQ_QUEUE_URL must be set" }
        require(ydb.connectionString.isNotBlank()) { "YDB_CONNECTION_STRING must be set" }
    }

    fun requireFolderId(): String {
        require(folderId.isNotBlank()) { "YC_FOLDER_ID must be set" }
        return folderId
    }

    class Storage(val endpoint: URI, val bucket: String)

    class Queue(val endpoint: URI, val url: String)

    class Ydb(val connectionString: String, val anonymousCredentials: String, val tableName: String)
}
