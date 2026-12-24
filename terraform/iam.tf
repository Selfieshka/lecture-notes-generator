locals {
  runtime_accounts = toset(["web", "worker"])
  folder_roles = {
    web_queue       = { account = "web", role = "ymq.writer" }
    worker_queue    = { account = "worker", role = "ymq.writer" }
    worker_speech   = { account = "worker", role = "ai.speechkit-stt.user" }
    worker_language = { account = "worker", role = "ai.languageModels.user" }
    trigger_queue   = { account = "trigger", role = "ymq.reader" }
    deploy_queue    = { account = "ymq-deploy", role = "ymq.admin" }
  }
}

resource "yandex_iam_service_account" "app" {
  for_each = setunion(local.runtime_accounts, toset(["trigger", "ymq-deploy"]))

  name = "${var.prefix}-sa-${each.key}"
}

resource "yandex_resourcemanager_folder_iam_member" "app" {
  for_each = local.folder_roles

  folder_id = var.folder_id
  role      = each.value.role
  member    = "serviceAccount:${yandex_iam_service_account.app[each.value.account].id}"
}

resource "yandex_iam_service_account_static_access_key" "ymq_deploy" {
  service_account_id = yandex_iam_service_account.app["ymq-deploy"].id
}

resource "yandex_lockbox_secret" "runtime" {
  for_each = local.runtime_accounts

  name = "${var.prefix}-${each.key}-keys"
}

resource "yandex_iam_service_account_static_access_key" "runtime" {
  for_each = local.runtime_accounts

  service_account_id = yandex_iam_service_account.app[each.key].id

  output_to_lockbox {
    secret_id            = yandex_lockbox_secret.runtime[each.key].id
    entry_for_access_key = "AWS_ACCESS_KEY_ID"
    entry_for_secret_key = "AWS_SECRET_ACCESS_KEY"
  }
}

resource "yandex_lockbox_secret_iam_binding" "runtime" {
  for_each = local.runtime_accounts

  secret_id = yandex_lockbox_secret.runtime[each.key].id
  role      = "lockbox.payloadViewer"
  members   = ["serviceAccount:${yandex_iam_service_account.app[each.key].id}"]
}
