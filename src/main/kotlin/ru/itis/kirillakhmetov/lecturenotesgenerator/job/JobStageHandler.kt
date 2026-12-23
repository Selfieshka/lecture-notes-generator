package ru.itis.kirillakhmetov.lecturenotesgenerator.job

interface JobStageHandler {
    val stage: JobStage
    fun handle(job: LectureJob): StageOutcome
}

sealed interface StageOutcome {
    data class Continue(
        val stage: JobStage,
        val delaySeconds: Int = 0,
        val operationId: String? = null,
        val audioPositionSeconds: Long? = null,
        val recognitionPositionSeconds: Long? = null,
        val summaryOffsetBytes: Long? = null,
    ) : StageOutcome {
        init {
            require(delaySeconds in 0..900) { "YMQ delay must be between 0 and 900 seconds" }
        }
    }

    data class Retry(val message: String) : StageOutcome
    data class Failure(val message: String) : StageOutcome
    data class Success(val pdfKey: String) : StageOutcome
}
