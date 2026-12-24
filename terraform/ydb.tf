locals {
  jobs_columns = {
    id                           = { type = "Utf8", not_null = true }
    created_at                   = { type = "Timestamp", not_null = true }
    title                        = { type = "Utf8", not_null = true }
    video_url                    = { type = "Utf8", not_null = true }
    deadline_at                  = { type = "Timestamp", not_null = true }
    ready_at                     = { type = "Timestamp", not_null = true }
    job_status                   = { type = "Utf8", not_null = true }
    job_stage                    = { type = "Utf8", not_null = true }
    stage_version                = { type = "Int64", not_null = true }
    row_revision                 = { type = "Int64", not_null = true }
    attempt_count                = { type = "Int32", not_null = true }
    lease_until                  = { type = "Timestamp", not_null = false }
    dispatch_at                  = { type = "Timestamp", not_null = false }
    audio_position_seconds       = { type = "Int64", not_null = false }
    recognition_position_seconds = { type = "Int64", not_null = false }
    summary_offset_bytes         = { type = "Int64", not_null = false }
    operation_id                 = { type = "Utf8", not_null = false }
    pdf_key                      = { type = "Utf8", not_null = false }
    error_message                = { type = "Utf8", not_null = false }
    finished_at                  = { type = "Timestamp", not_null = false }
    cleanup_pending              = { type = "Bool", not_null = true }
  }
}

resource "yandex_ydb_database_serverless" "jobs" {
  name        = "${var.prefix}-db"
  location_id = "ru-central1"
  sleep_after = 90
}

resource "yandex_ydb_table" "jobs" {
  connection_string = yandex_ydb_database_serverless.jobs.ydb_full_endpoint
  path              = "${var.prefix}-jobs-table"
  primary_key       = ["id"]

  dynamic "column" {
    for_each = local.jobs_columns

    content {
      name     = column.key
      type     = column.value.type
      not_null = column.value.not_null
    }
  }
}

resource "yandex_ydb_database_iam_binding" "runtime" {
  database_id = yandex_ydb_database_serverless.jobs.id
  role        = "ydb.editor"
  members     = [for name in local.runtime_accounts : "serviceAccount:${yandex_iam_service_account.app[name].id}"]
}
