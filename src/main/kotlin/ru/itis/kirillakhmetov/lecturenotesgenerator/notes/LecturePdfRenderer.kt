package ru.itis.kirillakhmetov.lecturenotesgenerator.notes

import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.PDPageContentStream
import org.apache.pdfbox.pdmodel.common.PDRectangle
import org.apache.pdfbox.pdmodel.font.PDType0Font
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Component
import ru.itis.kirillakhmetov.lecturenotesgenerator.config.properties.AppProperties
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.nio.file.Path

@Component
@Profile("cloud")
@ConditionalOnProperty(name = ["app.mode"], havingValue = "worker")
class LecturePdfRenderer(properties: AppProperties) {
    private val fontPath = properties.pdfFontPath

    fun render(title: String, notes: String): ByteArray = PDDocument().use { document ->
        val font = Files.newInputStream(Path.of(fontPath)).use { PDType0Font.load(document, it, true) }
        document.documentInformation.title = title

        val lines = buildList {
            for (paragraph in title.lineSequence()) {
                wrap(paragraph, font, 20f).mapTo(this) { Line(it, 20f, 27f) }
            }
            add(Line("", 11f, 12f))
            for (paragraph in notes.lineSequence()) {
                wrap(paragraph, font, 11f).mapTo(this) { Line(it, 11f, 16f) }
            }
        }

        var index = 0
        while (index < lines.size) {
            val page = PDPage(PDRectangle.A4)
            document.addPage(page)
            PDPageContentStream(document, page).use { stream ->
                stream.beginText()
                stream.newLineAtOffset(MARGIN, page.mediaBox.height - MARGIN)
                var remaining = page.mediaBox.height - 2 * MARGIN
                while (index < lines.size && remaining >= lines[index].height) {
                    val line = lines[index++]
                    stream.newLineAtOffset(0f, -line.height)
                    if (line.text.isNotEmpty()) {
                        stream.setFont(font, line.fontSize)
                        stream.showText(line.text)
                    }
                    remaining -= line.height
                }
                stream.endText()
            }
        }

        ByteArrayOutputStream().use { output ->
            document.save(output)
            output.toByteArray()
        }
    }

    private fun wrap(text: String, font: PDType0Font, size: Float): List<String> {
        val lines = mutableListOf<String>()
        val line = StringBuilder()
        val maxWidth = PDRectangle.A4.width - 2 * MARGIN
        val spaceWidth = font.getStringWidth(" ") * size / 1000
        var width = 0f

        fun nextLine() {
            lines += line.toString()
            line.clear()
            width = 0f
        }

        for (original in text.split(WHITESPACE).filter { it.isNotEmpty() }) {
            val word = buildString {
                original.codePoints().forEach { code ->
                    val glyph = Character.toString(code)
                    val printable = try {
                        font.getStringWidth(glyph)
                        glyph
                    } catch (_: IllegalArgumentException) {
                        "?"
                    }
                    append(printable)
                }
            }
            val wordWidth = font.getStringWidth(word) * size / 1000
            if (line.isNotEmpty() && width + spaceWidth + wordWidth > maxWidth) nextLine()

            if (wordWidth > maxWidth) {
                word.codePoints().forEach { code ->
                    val glyph = Character.toString(code)
                    val glyphWidth = font.getStringWidth(glyph) * size / 1000
                    if (width + glyphWidth > maxWidth) nextLine()
                    line.append(glyph)
                    width += glyphWidth
                }
            } else {
                if (line.isNotEmpty()) {
                    line.append(' ')
                    width += spaceWidth
                }
                line.append(word)
                width += wordWidth
            }
        }
        nextLine()
        return lines
    }

    private data class Line(val text: String, val fontSize: Float, val height: Float)

    private companion object {
        const val MARGIN = 48f
        val WHITESPACE = Regex("(?U)\\s+")
    }
}
