resource "yandex_container_registry" "app" {
  name = "${var.prefix}-registry"
}

resource "yandex_container_registry_iam_binding" "runtime" {
  registry_id = yandex_container_registry.app.id
  role        = "container-registry.images.puller"
  members     = [for name in local.runtime_accounts : "serviceAccount:${yandex_iam_service_account.app[name].id}"]
}

resource "terraform_data" "registry_images" {
  input = {
    registry_id = yandex_container_registry.app.id
    repository  = "${yandex_container_registry.app.id}/${var.prefix}-app"
  }

  provisioner "local-exec" {
    when        = destroy
    interpreter = ["bash", "-c"]
    environment = {
      REGISTRY_ID = self.input.registry_id
      REPOSITORY  = self.input.repository
    }
    command = <<-SHELL
      set -euo pipefail
      export YC_IAM_TOKEN="$YC_TOKEN"
      image_ids=$(yc container image list --registry-id "$REGISTRY_ID" --format json |
        python3 -c 'import json,sys; print("\n".join(image["id"] for image in json.load(sys.stdin) if image["name"] == sys.argv[1]))' "$REPOSITORY")
      if [ -n "$image_ids" ]; then
        while IFS= read -r image_id; do
          yc container image delete --id "$image_id"
        done <<< "$image_ids"
      fi
    SHELL
  }
}
