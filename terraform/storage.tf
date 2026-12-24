resource "yandex_storage_bucket" "notes" {
  folder_id     = var.folder_id
  bucket        = "${var.prefix}-notes"
  force_destroy = true

  anonymous_access_flags {
    read        = false
    list        = false
    config_read = false
  }

  lifecycle_rule {
    id                                     = "${var.prefix}-temporary-files"
    enabled                                = true
    abort_incomplete_multipart_upload_days = 2

    filter {
      prefix = "tmp/"
    }

    expiration {
      days = 2
    }
  }
}

resource "yandex_storage_bucket_iam_binding" "runtime" {
  for_each = {
    web    = "storage.viewer"
    worker = "storage.editor"
  }

  bucket  = yandex_storage_bucket.notes.bucket
  role    = each.value
  members = ["serviceAccount:${yandex_iam_service_account.app[each.key].id}"]
}
