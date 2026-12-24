# Генератор конспектов лекций

Приложение для генерации краткого конспекта по видео

## Используемые сервисы Yandex Cloud

- Serverless Containers
- Триггеры Message Queue и Timer
- Message Queue
- Managed Service for YDB
- Object Storage
- Container Registry
- Identity and Access Management
- Lockbox
- Resource Manager
- SpeechKit
- YandexGPT в AI Studio

## Развёртывание

Команды выполняются в Linux x64. Нужны Java 21, Terraform, Yandex Cloud CLI, Python 3 и Docker. Предварительно нужно настроить `yc` по документации Yandex.

1. Перейдите в корень репозитория. Узнайте ID своего облака и каталога

   ```bash
   yc resource-manager cloud get vvot
   yc resource-manager folder get vvot15
   cp terraform/terraform.tfvars.example terraform/terraform.tfvars
   ```

   Заполните в `terraform/terraform.tfvars` параметры `cloud_id` и `folder_id`. `prefix` задаёт начало имён ресурсов

2.  Проверьте план терраформа и примените его

   ```bash
   export YC_TOKEN="$(yc iam create-token)"
   terraform -chdir=terraform plan
   terraform -chdir=terraform apply
   ```

   Terraform создаёт таблицу YDB, собирает JAR, публикует docker образ и настраивает контейнеры с триггерами. Значения ключей хранятся в Lockbox

3. Откройте `web_url`. Отправьте форму с названием и публичной ссылкой на видео MP4. После перенаправления на список задач обновляйте список вручную. Когда задача получит статус «Успешно завершено», скачайте PDF.

## Удаление ресурсов

Перед удалением ресурсов сначала просмотрите план, потом удаляйте

```bash
export YC_TOKEN="$(yc iam create-token)"
terraform -chdir=terraform plan -destroy
terraform -chdir=terraform destroy
```
