package ru.itis.kirillakhmetov.lecturenotesgenerator.cloud

import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Repository
import ru.itis.kirillakhmetov.lecturenotesgenerator.job.JobRepository
import ru.itis.kirillakhmetov.lecturenotesgenerator.job.JobStage
import ru.itis.kirillakhmetov.lecturenotesgenerator.job.JobStatus
import ru.itis.kirillakhmetov.lecturenotesgenerator.job.LectureJob
import tech.ydb.common.transaction.TxMode
import tech.ydb.query.QueryClient
import tech.ydb.query.settings.ExecuteQuerySettings
import tech.ydb.query.tools.QueryReader
import tech.ydb.query.tools.SessionRetryContext
import tech.ydb.table.query.Params
import tech.ydb.table.result.ResultSetReader
import tech.ydb.table.values.OptionalType
import tech.ydb.table.values.PrimitiveType
import tech.ydb.table.values.PrimitiveValue
import tech.ydb.table.values.StructValue
import java.time.Duration
import java.time.Instant
import java.util.UUID

@Repository
@Profile("cloud")
class YdbJobRepository(
    client: QueryClient,
    properties: CloudProperties,
) : JobRepository {
    private val tableName = properties.ydb.tableName
    private val table = "`$tableName`"
    private val requestSettings = ExecuteQuerySettings.newBuilder().withRequestTimeout(Duration.ofSeconds(5)).build()
    private val retryContext = SessionRetryContext.create(client)
        .maxRetries(3)
        .sessionCreationTimeout(Duration.ofSeconds(5))
        .build()

    init {
        require(tableName.matches(Regex("[a-zA-Z0-9_-]+"))) { "Invalid YDB_JOBS_TABLE" }
    }

    override fun save(job: LectureJob) {
        execute(
            $$"""
                $$ROW_PARAMETER
                INSERT INTO $$table
                SELECT * FROM AS_TABLE(AsList($job));
            """.trimIndent(),
            Params.of("\$job", job.rowValue()),
            TxMode.SERIALIZABLE_RW,
        )
    }

    override fun findAll(): List<LectureJob> = buildList {
        val rows = execute("SELECT * FROM $table;").getResultSet(0)
        while (rows.next()) add(rows.job())
    }

    override fun findById(id: UUID): LectureJob? {
        val rows = execute(
            $$"""
                DECLARE $id AS Utf8;
                SELECT * FROM $$table WHERE id = $id;
            """.trimIndent(),
            Params.of("\$id", PrimitiveValue.newText(id.toString())),
        ).getResultSet(0)
        return if (rows.next()) rows.job() else null
    }

    override fun findRecoverable(now: Instant, limit: Int): List<UUID> = buildList {
        val rows = execute(
            $$"""
                DECLARE $now AS Timestamp;
                DECLARE $limit AS Uint64;
                SELECT id FROM $$table
                WHERE job_status IN ('QUEUED', 'PROCESSING')
                    AND (deadline_at <= $now OR lease_until <= $now OR dispatch_at <= $now)
                ORDER BY deadline_at, id
                LIMIT $limit;
            """.trimIndent(),
            Params.of("\$now", PrimitiveValue.newTimestamp(now), "\$limit", PrimitiveValue.newUint64(limit.toLong())),
        ).getResultSet(0)
        while (rows.next()) add(UUID.fromString(rows.getColumn("id").text))
    }

    override fun findPendingCleanup(now: Instant, limit: Int): List<UUID> = buildList {
        val rows = execute(
            $$"""
                DECLARE $now AS Timestamp;
                DECLARE $limit AS Uint64;
                SELECT id FROM $$table
                WHERE job_status IN ('SUCCEEDED', 'FAILED')
                    AND cleanup_pending
                    AND (lease_until IS NULL OR lease_until <= $now)
                ORDER BY finished_at, id
                LIMIT $limit;
            """.trimIndent(),
            Params.of("\$now", PrimitiveValue.newTimestamp(now), "\$limit", PrimitiveValue.newUint64(limit.toLong())),
        ).getResultSet(0)
        while (rows.next()) add(UUID.fromString(rows.getColumn("id").text))
    }

    override fun replace(job: LectureJob, expectedRevision: Long): Boolean =
        execute(
            $$"""
                $$ROW_PARAMETER
                DECLARE $expected AS Int64;
                UPDATE $$table SET
                    ready_at = $job.ready_at,
                    job_status = $job.job_status,
                    job_stage = $job.job_stage,
                    stage_version = $job.stage_version,
                    row_revision = $job.row_revision,
                    attempt_count = $job.attempt_count,
                    lease_until = $job.lease_until,
                    dispatch_at = $job.dispatch_at,
                    audio_position_seconds = $job.audio_position_seconds,
                    recognition_position_seconds = $job.recognition_position_seconds,
                    summary_offset_bytes = $job.summary_offset_bytes,
                    operation_id = $job.operation_id,
                    pdf_key = $job.pdf_key,
                    error_message = $job.error_message,
                    finished_at = $job.finished_at,
                    cleanup_pending = $job.cleanup_pending
                WHERE id = $job.id AND row_revision = $expected
                RETURNING id;
            """.trimIndent(),
            Params.of("\$job", job.rowValue(), "\$expected", PrimitiveValue.newInt64(expectedRevision)),
            TxMode.SERIALIZABLE_RW,
        ).getResultSet(0).next()

    private fun execute(query: String, parameters: Params = Params.empty(), mode: TxMode = TxMode.SNAPSHOT_RO) =
        retryContext.supplyResult { session ->
            QueryReader.readFrom(session.createQuery(query, mode, parameters, requestSettings))
        }
            .join()
            .value

    private fun LectureJob.rowValue(): StructValue = StructValue.of(
        mapOf(
            "id" to PrimitiveValue.newText(id.toString()),
            "created_at" to PrimitiveValue.newTimestamp(createdAt),
            "title" to PrimitiveValue.newText(title),
            "video_url" to PrimitiveValue.newText(videoUrl),
            "deadline_at" to PrimitiveValue.newTimestamp(deadlineAt),
            "ready_at" to PrimitiveValue.newTimestamp(readyAt),
            "job_status" to PrimitiveValue.newText(status.name),
            "job_stage" to PrimitiveValue.newText(stage.name),
            "stage_version" to PrimitiveValue.newInt64(version),
            "row_revision" to PrimitiveValue.newInt64(revision),
            "attempt_count" to PrimitiveValue.newInt32(attempts),
            "lease_until" to optionalTimestamp(leaseUntil),
            "dispatch_at" to optionalTimestamp(dispatchAt),
            "audio_position_seconds" to optionalInt64(audioPositionSeconds),
            "recognition_position_seconds" to optionalInt64(recognitionPositionSeconds),
            "summary_offset_bytes" to optionalInt64(summaryOffsetBytes),
            "operation_id" to optionalText(operationId),
            "pdf_key" to optionalText(pdfKey),
            "error_message" to optionalText(errorMessage),
            "finished_at" to optionalTimestamp(finishedAt),
            "cleanup_pending" to PrimitiveValue.newBool(cleanupPending),
        ),
    )

    private fun ResultSetReader.job() = LectureJob(
        id = UUID.fromString(getColumn("id").text),
        createdAt = getColumn("created_at").timestamp,
        title = getColumn("title").text,
        videoUrl = getColumn("video_url").text,
        deadlineAt = getColumn("deadline_at").timestamp,
        readyAt = getColumn("ready_at").timestamp,
        status = JobStatus.valueOf(getColumn("job_status").text),
        stage = JobStage.valueOf(getColumn("job_stage").text),
        version = getColumn("stage_version").int64,
        revision = getColumn("row_revision").int64,
        attempts = getColumn("attempt_count").int32,
        leaseUntil = timestampOrNull("lease_until"),
        dispatchAt = timestampOrNull("dispatch_at"),
        audioPositionSeconds = int64OrNull("audio_position_seconds"),
        recognitionPositionSeconds = int64OrNull("recognition_position_seconds"),
        summaryOffsetBytes = int64OrNull("summary_offset_bytes"),
        operationId = textOrNull("operation_id"),
        pdfKey = textOrNull("pdf_key"),
        errorMessage = textOrNull("error_message"),
        finishedAt = timestampOrNull("finished_at"),
        cleanupPending = getColumn("cleanup_pending").bool,
    )

    private fun ResultSetReader.timestampOrNull(name: String): Instant? =
        getColumn(name).let { if (it.isOptionalItemPresent) it.optionalItem.timestamp else null }

    private fun ResultSetReader.int64OrNull(name: String) =
        getColumn(name).let { if (it.isOptionalItemPresent) it.optionalItem.int64 else null }

    private fun ResultSetReader.textOrNull(name: String): String? =
        getColumn(name).let { if (it.isOptionalItemPresent) it.optionalItem.text else null }

    private fun optionalTimestamp(value: Instant?) =
        value?.let { PrimitiveValue.newTimestamp(it).makeOptional() } ?: OptionalType.of(PrimitiveType.Timestamp).emptyValue()

    private fun optionalInt64(value: Long?) =
        value?.let { PrimitiveValue.newInt64(it).makeOptional() } ?: OptionalType.of(PrimitiveType.Int64).emptyValue()

    private fun optionalText(value: String?) =
        value?.let { PrimitiveValue.newText(it).makeOptional() } ?: OptionalType.of(PrimitiveType.Text).emptyValue()

    private companion object {
        val ROW_PARAMETER = $$"""
            DECLARE $job AS Struct<
                id: Utf8, created_at: Timestamp, title: Utf8, video_url: Utf8,
                deadline_at: Timestamp, ready_at: Timestamp, job_status: Utf8, job_stage: Utf8,
                stage_version: Int64, row_revision: Int64, attempt_count: Int32,
                lease_until: Timestamp?, dispatch_at: Timestamp?, audio_position_seconds: Int64?,
                recognition_position_seconds: Int64?, summary_offset_bytes: Int64?, operation_id: Utf8?,
                pdf_key: Utf8?, error_message: Utf8?, finished_at: Timestamp?, cleanup_pending: Bool
            >;
        """.trimIndent()
    }
}
