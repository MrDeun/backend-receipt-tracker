package org.example.config

import java.nio.file.Path
import java.nio.file.Paths

data class AppConfig(
    val host: String = "0.0.0.0",
    val port: Int = 8080,
    val dataDir: Path = Paths.get("data"),
    val apiKey: String? = null,
    val ocrEnabled: Boolean = true,
    val ocrEngine: String = "auto",
    val ocrLanguage: String = "eng",
    val tessdataPath: String? = detectTessdata(),
    val maxUploadBytes: Long = 15L * 1024 * 1024,
    val maxListLimit: Int = 200,
    val defaultListLimit: Int = 50,
) {
    val dbFile: Path get() = dataDir.resolve("receipts.db")
    val uploadsDir: Path get() = dataDir.resolve("uploads")

    companion object {
        fun fromEnv(env: Map<String, String> = System.getenv()): AppConfig {
            fun value(key: String): String? = env[key]?.takeIf { it.isNotBlank() }

            return AppConfig(
                host = value("HOST") ?: "0.0.0.0",
                port = value("PORT")?.toIntOrNull() ?: 8080,
                dataDir = Paths.get(value("DATA_DIR") ?: "data"),
                apiKey = value("API_KEY"),
                ocrEnabled = value("OCR_ENABLED")?.toBooleanStrictOrNull() ?: true,
                ocrEngine = value("OCR_ENGINE") ?: "auto",
                ocrLanguage = value("OCR_LANG") ?: "eng",
                tessdataPath = value("TESSDATA_PATH") ?: detectTessdata(),
                maxUploadBytes = value("MAX_UPLOAD_BYTES")?.toLongOrNull() ?: (15L * 1024 * 1024),
            )
        }

        fun detectTessdata(): String? {
            val candidates = listOfNotNull(
                System.getenv("TESSDATA_PREFIX"),
                System.getenv("TESSDATA_PATH"),
                "/usr/share/tesseract/tessdata",
                "/usr/share/tesseract-ocr/5/tessdata",
                "/usr/share/tesseract-ocr/4.00/tessdata",
                "/usr/share/tessdata",
                "/usr/local/share/tessdata",
                "/opt/homebrew/share/tessdata",
            )
            return candidates.firstOrNull { path ->
                val dir = Paths.get(path)
                val entries = dir.toFile().listFiles()
                dir.toFile().isDirectory && entries != null &&
                    entries.any { it.name.endsWith(".traineddata") }
            }
        }
    }
}
