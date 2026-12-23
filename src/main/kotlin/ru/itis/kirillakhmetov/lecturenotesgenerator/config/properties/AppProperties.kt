package ru.itis.kirillakhmetov.lecturenotesgenerator.config.properties

import org.springframework.boot.context.properties.ConfigurationProperties
import java.time.Duration

@ConfigurationProperties("app")
class AppProperties(
    val jobProcessingTimeout: Duration,
    val pdfFontPath: String,
)
