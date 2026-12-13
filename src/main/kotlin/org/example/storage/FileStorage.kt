package org.example.storage

import java.nio.file.Files
import java.nio.file.Path
import java.util.UUID

class FileStorage(private val uploadsDir: Path) {

    init {
        Files.createDirectories(uploadsDir)
    }

    fun save(image: ByteArray, originalName: String?, contentType: String?): String {
        val extension = extensionFor(originalName, contentType)
        val fileName = "${UUID.randomUUID()}$extension"
        Files.write(uploadsDir.resolve(fileName), image)
        return "/uploads/$fileName"
    }

    fun resolve(fileName: String): Path? {
        if (!fileName.matches(Regex("[A-Za-z0-9._-]+"))) return null
        val path = uploadsDir.resolve(fileName).normalize()
        if (!path.startsWith(uploadsDir.normalize())) return null
        if (!Files.isRegularFile(path)) return null
        return path
    }

    private fun extensionFor(originalName: String?, contentType: String?): String {
        val byType = when (contentType?.lowercase()?.substringBefore(';')) {
            "image/jpeg", "image/jpg" -> ".jpg"
            "image/png" -> ".png"
            "image/webp" -> ".webp"
            "image/tiff" -> ".tiff"
            "image/bmp" -> ".bmp"
            "image/heic", "image/heif" -> ".heic"
            else -> null
        }
        if (byType != null) return byType

        val byName = originalName
            ?.substringAfterLast('.', missingDelimiterValue = "")
            ?.lowercase()
            ?.takeIf { it in setOf("jpg", "jpeg", "png", "webp", "tiff", "tif", "bmp", "heic") }
        if (byName != null) return if (byName == "jpeg") ".jpg" else ".$byName"

        return ".bin"
    }

    companion object {
        val ALLOWED_CONTENT_TYPES = setOf(
            "image/jpeg",
            "image/jpg",
            "image/png",
            "image/webp",
            "image/tiff",
            "image/bmp",
            "image/heic",
            "image/heif",
            "application/octet-stream",
        )
    }
}
