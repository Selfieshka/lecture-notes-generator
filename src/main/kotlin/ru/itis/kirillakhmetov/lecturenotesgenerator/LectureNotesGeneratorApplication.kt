package ru.itis.kirillakhmetov.lecturenotesgenerator

import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication

@SpringBootApplication
class LectureNotesGeneratorApplication

fun main(args: Array<String>) {
    runApplication<LectureNotesGeneratorApplication>(*args)
}
