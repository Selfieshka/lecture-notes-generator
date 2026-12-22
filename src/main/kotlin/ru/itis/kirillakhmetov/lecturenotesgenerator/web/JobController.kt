package ru.itis.kirillakhmetov.lecturenotesgenerator.web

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
class JobController(private val jobs: JobService) {
    @GetMapping("/")
    fun showForm(): String = "job-form"

    @PostMapping("/jobs")
    fun create(
        @RequestParam(name = "title", defaultValue = "") title: String,
        @RequestParam(name = "videoUrl", defaultValue = "") videoUrl: String,
    ): ModelAndView {
        val missingTitle = title.isBlank()
        val missingVideoUrl = videoUrl.isBlank()

        if (missingTitle || missingVideoUrl) {
            return ModelAndView(
                "job-form",
                mapOf(
                    "titleInput" to title,
                    "videoUrlInput" to videoUrl,
                    "missingTitle" to missingTitle,
                    "missingVideoUrl" to missingVideoUrl,
                ),
                HttpStatus.BAD_REQUEST,
            )
        }

        jobs.create(title, videoUrl)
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
