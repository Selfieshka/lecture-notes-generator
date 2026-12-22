package ru.itis.kirillakhmetov.lecturenotesgenerator

import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.boot.runApplication
import ru.itis.kirillakhmetov.lecturenotesgenerator.config.properties.AppProperties

@SpringBootApplication
@EnableConfigurationProperties(AppProperties::class)
class LectureNotesGeneratorApplication

fun main(args: Array<String>) {
    runApplication<LectureNotesGeneratorApplication>(*args)
}
