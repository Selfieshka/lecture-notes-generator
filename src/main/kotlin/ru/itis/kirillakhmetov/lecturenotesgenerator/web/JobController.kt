package ru.itis.kirillakhmetov.lecturenotesgenerator.web

import org.slf4j.LoggerFactory
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Controller
import org.springframework.ui.Model
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.servlet.ModelAndView
import org.springframework.web.servlet.view.RedirectView
import ru.itis.kirillakhmetov.lecturenotesgenerator.job.JobService

@Controller
@ConditionalOnProperty(name = ["app.mode"], havingValue = "web", matchIfMissing = true)
class JobController(private val jobs: JobService) {
    private val logger = LoggerFactory.getLogger(javaClass)

    @GetMapping("/")
    fun showForm(): String = "job-form"

    @PostMapping("/jobs")
    fun create(
        @RequestParam(name = "title", defaultValue = "") title: String,
        @RequestParam(name = "videoUrl", defaultValue = "") videoUrl: String,
    ): ModelAndView {
        val missingTitle = title.isBlank()
        val missingVideoUrl = videoUrl.isBlank()
        val enteredFields = mapOf("titleInput" to title, "videoUrlInput" to videoUrl)

        if (missingTitle || missingVideoUrl) {
            return ModelAndView(
                "job-form",
                enteredFields + mapOf(
                    "missingTitle" to missingTitle,
                    "missingVideoUrl" to missingVideoUrl,
                ),
                HttpStatus.BAD_REQUEST,
            )
        }

        try {
            jobs.create(title, videoUrl)
        } catch (error: RuntimeException) {
            logger.warn("Job registration failed ({})", error.javaClass.simpleName)
            return ModelAndView(
                "job-form",
                enteredFields + ("registrationError" to "Не удалось зарегистрировать задачу. Попробуйте ещё раз."),
                HttpStatus.SERVICE_UNAVAILABLE,
            )
        }
        val redirect = RedirectView("/jobs", true).apply {
            setStatusCode(HttpStatus.SEE_OTHER)
        }
        return ModelAndView(redirect)
    }

    @GetMapping("/jobs")
    fun list(model: Model): String {
        model.addAttribute("jobs", jobs.list())
        return "job-list"
    }
}
