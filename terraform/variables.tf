variable "cloud_id" {
  description = "Yandex Cloud ID"
  type        = string
  nullable    = false
}

variable "folder_id" {
  description = "Yandex Cloud folder ID"
  type        = string
  nullable    = false
}

variable "prefix" {
  description = "Prefix for project resources"
  type        = string
  default     = "vvot15"
  nullable    = false
}
