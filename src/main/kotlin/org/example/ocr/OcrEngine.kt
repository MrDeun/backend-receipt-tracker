package org.example.ocr

import io.ktor.http.HttpStatusCode
import org.example.config.AppConfig
import org.example.support.ApiException
import org.slf4j.LoggerFactory
import java.nio.file.Files
import java.nio.file.Path

internal class OcrUnavailableException(message: String, cause: Throwable? = null) :
    RuntimeException(message, cause)

internal interface OcrEngine {
    fun extractText(image: ByteArray, language: String): String
    val displayName: String
}

internal class Tess4jOcrEngine(private val tessdataPath: String?) : OcrEngine {
    override val displayName: String = "tess4j"

    override fun extractText(image: ByteArray, language: String): String {
        val temp = Files.createTempFile("receipt-ocr-", ".png")
        return try {
            Files.write(temp, image)
            val tesseract = try {
                net.sourceforge.tess4j.Tesseract().apply {
                    tessdataPath?.let { setDatapath(it) }
                    setLanguage(language)
                }
            } catch (error: Throwable) {
                throw OcrUnavailableException("Tess4J native library unavailable: ${error.message}", error)
            }
            try {
                tesseract.doOCR(temp.toFile())
            } catch (error: Throwable) {
                throw OcrUnavailableException("Tess4J OCR failed: ${error.message}", error)
            }
        } finally {
            runCatching { Files.deleteIfExists(temp) }
        }
    }
}

internal class CliOcrEngine : OcrEngine {
    override val displayName: String = "tesseract-cli"

    override fun extractText(image: ByteArray, language: String): String {
        val temp = Files.createTempFile("receipt-ocr-", ".png")
        return try {
            Files.write(temp, image)
            extractWithCli(temp, language)
        } finally {
            runCatching { Files.deleteIfExists(temp) }
        }
    }

    private fun extractWithCli(file: Path, language: String): String {
        val process = try {
            ProcessBuilder("tesseract", file.toAbsolutePath().toString(), "stdout", "-l", language)
                .redirectErrorStream(true)
                .start()
        } catch (error: Throwable) {
            throw OcrUnavailableException(
                "Tesseract command not found. Install tesseract or run the server with OCR disabled.",
                error,
            )
        }

        val output = process.inputStream.readBytes().toString(Charsets.UTF_8)
        val exitCode = process.waitFor()
        if (exitCode != 0) {
            throw OcrUnavailableException("Tesseract exited with code $exitCode: ${output.take(500)}")
        }
        return output
    }
}

internal class AutoOcrEngine(
    private val primary: OcrEngine,
    private val fallback: OcrEngine,
) : OcrEngine {
    private val logger = LoggerFactory.getLogger(AutoOcrEngine::class.java)
    private val lock = Any()
    private var active: OcrEngine = primary

    override val displayName: String
        get() = active.displayName

    override fun extractText(image: ByteArray, language: String): String {
        val engine = active
        return try {
            engine.extractText(image, language)
        } catch (primaryError: Throwable) {
            val next = synchronized(lock) {
                if (active === engine) {
                    logger.warn(
                        "OCR engine '{}' failed ({}), switching to '{}'",
                        engine.displayName,
                        primaryError.message,
                        fallback.displayName,
                    )
                    active = fallback
                }
                active
            }
            try {
                next.extractText(image, language)
            } catch (fallbackError: Throwable) {
                throw ApiException(
                    HttpStatusCode.ServiceUnavailable,
                    "ocr_unavailable",
                    "OCR failed. Primary: ${primaryError.message}. Fallback: ${fallbackError.message}",
                )
            }
        }
    }
}

class OcrService(private val config: AppConfig) {
    private val logger = LoggerFactory.getLogger(OcrService::class.java)
    private val engine: OcrEngine = selectEngine()

    val enabled: Boolean get() = config.ocrEnabled
    val engineName: String get() = if (config.ocrEnabled) engine.displayName else "disabled"

    fun extractText(image: ByteArray, language: String?): String {
        if (!config.ocrEnabled) {
            throw ApiException(
                HttpStatusCode.ServiceUnavailable,
                "ocr_disabled",
                "OCR is disabled on this server. Send recognized text instead.",
            )
        }
        val selectedLanguage = validateLanguage(language ?: config.ocrLanguage)
        return engine.extractText(image, selectedLanguage)
    }

    private fun validateLanguage(language: String): String {
        val pattern = Regex("[A-Za-z_]{2,32}(\\+[A-Za-z_]{2,32})*")
        if (!pattern.matches(language)) {
            throw ApiException(
                HttpStatusCode.BadRequest,
                "invalid_language",
                "language must look like 'eng' or 'eng+chi_sim'",
            )
        }
        return language
    }

    private fun selectEngine(): OcrEngine {
        val tess4j = Tess4jOcrEngine(config.tessdataPath)
        val cli = CliOcrEngine()
        return when (config.ocrEngine.lowercase()) {
            "tess4j" -> tess4j
            "cli", "tesseract" -> cli
            "auto" -> AutoOcrEngine(tess4j, cli)
            else -> {
                logger.warn("Unknown OCR_ENGINE '{}', falling back to auto", config.ocrEngine)
                AutoOcrEngine(tess4j, cli)
            }
        }
    }
}
