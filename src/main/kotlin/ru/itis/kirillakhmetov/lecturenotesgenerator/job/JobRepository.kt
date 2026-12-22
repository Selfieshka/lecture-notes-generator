package ru.itis.kirillakhmetov.lecturenotesgenerator.job

interface JobRepository {
    fun save(job: LectureJob)
    fun findAll(): List<LectureJob>
}
