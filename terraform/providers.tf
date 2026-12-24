terraform {
  required_providers {
    yandex = {
      source  = "yandex-cloud/yandex"
    }
  }

  backend "local" {}
}

provider "yandex" {
  cloud_id  = var.cloud_id
  folder_id = var.folder_id
}
