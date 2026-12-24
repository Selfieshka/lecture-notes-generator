locals {
  app_image = "cr.yandex/${terraform_data.registry_images.input.repository}:latest"
}

resource "terraform_data" "app_image" {
  input            = local.app_image
  triggers_replace = local.app_image

  provisioner "local-exec" {
    working_dir = abspath("${path.module}/..")
    interpreter = ["bash", "-c"]
    environment = {
      APP_IMAGE = self.input
    }
    command = <<-SHELL
      set -eu
      bash ./gradlew bootJar
      docker build --provenance=false -t "$APP_IMAGE" .
      YC_IAM_TOKEN="$YC_TOKEN" docker push "$APP_IMAGE"
    SHELL
  }
}

resource "yandex_serverless_container" "app" {
  for_each = local.runtime_accounts

  name               = "${var.prefix}-${each.key}"
  service_account_id = yandex_iam_service_account.app[each.key].id
  cores              = 1
  memory             = each.key == "worker" ? 1024 : 512
  concurrency        = 1
  execution_timeout  = each.key == "worker" ? "300s" : "60s"

  image {
    url = terraform_data.app_image.output
    environment = merge({
      SPRING_PROFILES_ACTIVE = "cloud"
      APP_MODE               = each.key
      YDB_CONNECTION_STRING  = yandex_ydb_database_serverless.jobs.ydb_full_endpoint
      YDB_JOBS_TABLE         = yandex_ydb_table.jobs.path
      YMQ_QUEUE_URL          = yandex_message_queue.jobs.id
      S3_BUCKET              = yandex_storage_bucket.notes.bucket
      YC_FOLDER_ID           = var.folder_id
    }, each.key == "web" ? { JOB_PROCESSING_TIMEOUT = "13m" } : {})
  }

  dynamic "secrets" {
    for_each = toset(["AWS_ACCESS_KEY_ID", "AWS_SECRET_ACCESS_KEY"])

    content {
      id                   = yandex_lockbox_secret.runtime[each.key].id
      version_id           = yandex_iam_service_account_static_access_key.runtime[each.key].output_to_lockbox_version_id
      key                  = secrets.key
      environment_variable = secrets.key
    }
  }

  depends_on = [
    yandex_container_registry_iam_binding.runtime,
    yandex_lockbox_secret_iam_binding.runtime,
    yandex_resourcemanager_folder_iam_member.app,
    yandex_storage_bucket_iam_binding.runtime,
    yandex_ydb_database_iam_binding.runtime,
  ]
}

resource "yandex_serverless_container_iam_binding" "web_public" {
  container_id = yandex_serverless_container.app["web"].id
  role         = "serverless-containers.containerInvoker"
  members      = ["system:allUsers"]
}

resource "yandex_serverless_container_iam_binding" "worker_trigger" {
  container_id = yandex_serverless_container.app["worker"].id
  role         = "serverless-containers.containerInvoker"
  members      = ["serviceAccount:${yandex_iam_service_account.app["trigger"].id}"]
}

resource "yandex_function_trigger" "queue" {
  name = "${var.prefix}-queue-trigger"

  message_queue {
    queue_id           = yandex_message_queue.jobs.arn
    service_account_id = yandex_iam_service_account.app["trigger"].id
    batch_cutoff       = 0
    batch_size         = 1
  }

  container {
    id                 = yandex_serverless_container.app["worker"].id
    service_account_id = yandex_iam_service_account.app["trigger"].id
  }

  depends_on = [yandex_serverless_container_iam_binding.worker_trigger]
}

resource "yandex_function_trigger" "timer" {
  name = "${var.prefix}-timer-trigger"

  timer {
    cron_expression = "* * * * ? *"
  }

  container {
    id                 = yandex_serverless_container.app["worker"].id
    service_account_id = yandex_iam_service_account.app["trigger"].id
  }

  depends_on = [yandex_serverless_container_iam_binding.worker_trigger]
}

output "web_url" {
  description = "Public HTTPS URL of the lecture notes web application"
  value       = yandex_serverless_container.app["web"].url
}
