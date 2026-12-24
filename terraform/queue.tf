resource "yandex_message_queue" "jobs_dlq" {
  name       = "${var.prefix}-jobs-dlq"
  access_key = sensitive(yandex_iam_service_account_static_access_key.ymq_deploy.access_key)
  secret_key = yandex_iam_service_account_static_access_key.ymq_deploy.secret_key

  depends_on = [yandex_resourcemanager_folder_iam_member.app["deploy_queue"]]
}

resource "yandex_message_queue" "jobs" {
  name                       = "${var.prefix}-jobs"
  access_key                 = sensitive(yandex_iam_service_account_static_access_key.ymq_deploy.access_key)
  secret_key                 = yandex_iam_service_account_static_access_key.ymq_deploy.secret_key
  visibility_timeout_seconds = 360

  redrive_policy = jsonencode({
    deadLetterTargetArn = yandex_message_queue.jobs_dlq.arn
    maxReceiveCount     = 3
  })
}
