package com.personal.gametranslator

import android.graphics.Bitmap
import android.graphics.Rect
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine

data class OcrResult(
    val speaker: String?,
    val body: String,
    val rawKey: String
)

class OcrHelper {
    fun close() = recognizer.close()
    private val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)

    suspend fun extractDialogue(
        bitmap: Bitmap,
        rotationDegrees: Int = 0,
        excludeRects: List<Rect> = emptyList(),
        scanZone: Rect? = null,
        isNovelMode: Boolean = false, filtering:Boolean=true
    ): OcrResult? {
        val visionText = recognize(bitmap, rotationDegrees)

        val validBlocks = visionText.textBlocks.filter { block ->
            val box = block.boundingBox ?: return@filter false
            if (isInsideExcludedRect(box, excludeRects)) return@filter false
            if (scanZone != null && !scanZone.contains(box.centerX(), box.centerY())) return@filter false
            if (filtering && !isNovelMode && isInQuickMenuCorner(box, bitmap, rotationDegrees)) return@filter false

            val raw = block.text.trim()
            if (raw.isBlank()) return@filter false
            if (filtering && isUiNoise(raw)) return@filter false
            true
        }.sortedBy { it.boundingBox?.top ?: 0 }

        if (validBlocks.isEmpty()) return null

        val cleanedBlocks = validBlocks.mapNotNull { block ->
            val rawLines = block.lines
                .map { it.text.trim() }
                .filter { it.isNotBlank() && (!filtering || !isUiNoise(it)) }

            if (rawLines.isEmpty()) return@mapNotNull null

            val sb = StringBuilder()
            for (line in rawLines) {
                if (sb.isEmpty()) {
                    sb.append(line)
                } else if (sb.endsWith("-")) {
                    sb.deleteCharAt(sb.length - 1)
                    sb.append(line)
                } else {
                    sb.append(' ').append(line)
                }
            }
            val joined = sb.toString().replace(Regex("\\s+"), " ").trim()
            if (joined.isBlank() || (filtering && isUiNoise(joined))) null else joined
        }

        if (cleanedBlocks.isEmpty()) return null

        if (isNovelMode) {
            val combined = cleanedBlocks.joinToString("\n\n")
            return OcrResult(speaker = null, body = combined, rawKey = combined)
        }

        if (cleanedBlocks.size == 2 && isLikelySpeaker(cleanedBlocks[0], cleanedBlocks[1])) {
            val speaker = cleanedBlocks[0]
            val body = cleanedBlocks[1]
            return OcrResult(speaker = speaker, body = body, rawKey = "$speaker\n$body")
        }

        if (cleanedBlocks.size >= 3 && isLikelySpeaker(cleanedBlocks[0], cleanedBlocks[1])) {
            val speaker = cleanedBlocks[0]
            val body = cleanedBlocks.drop(1).joinToString("\n")
            return OcrResult(speaker = speaker, body = body, rawKey = "$speaker\n$body")
        }

        val combined = cleanedBlocks.joinToString("\n")
        return OcrResult(speaker = null, body = combined, rawKey = combined)
    }

    private fun isLikelySpeaker(first: String, second: String): Boolean {
        if (first.length > 26) return false
        val lower = first.lowercase()
        if (lower.startsWith("by ") || lower.startsWith("chapter ") ||
            lower.startsWith("part ") || lower.startsWith("episode ") ||
            lower.contains("http") || lower.contains(".com")
        ) return false
        val words = first.split(Regex("\\s+"))
        if (words.size > 3) return false
        if (first.endsWith(".") || first.endsWith("?") || first.endsWith("!") || first.endsWith(",")) return false
        return second.length > first.length + 6 || second.contains(Regex("[.?!]"))
    }

    private fun isInsideExcludedRect(box: Rect, excludeRects: List<Rect>): Boolean {
        if (excludeRects.isEmpty()) return false
        val centerX = box.centerX()
        val centerY = box.centerY()
        return excludeRects.any { rect ->
            rect.contains(centerX, centerY) || Rect.intersects(box, rect)
        }
    }

    private fun isInQuickMenuCorner(box: Rect, bitmap: Bitmap, rotationDegrees: Int): Boolean {
        if (rotationDegrees != 0) return false
        val isBottomRight = box.left > (bitmap.width * 0.84f).toInt() &&
            box.top > (bitmap.height * 0.55f).toInt()
        val isTopRightMenu = box.left > (bitmap.width * 0.88f).toInt() &&
            box.bottom < (bitmap.height * 0.22f).toInt()
        return isBottomRight || isTopRightMenu
    }

    private fun isUiNoise(text: String): Boolean {
        val t = text.trim()
        if (t.length <= 1) return true
        if (Regex("^Q\\.?[SLG]+(\\s+Q\\.?[SLG]+)*$", RegexOption.IGNORE_CASE).matches(t)) return true
        if (Regex("^(Q\\.S|Q\\.L|QS|QL|Q\\.SG|QSG|AUTO|SKIP|SAVE|LOAD|MENU|LOG|BACK|HIDE|CONFIG|PREFS)+$", RegexOption.IGNORE_CASE).matches(t)) return true
        if (Regex("^(.)\\1{2,}$").matches(t)) return true
        if (Regex("^[0-9\\p{Punct}\\s]+$").matches(t)) return true
        return false
    }

    private suspend fun recognize(bitmap: Bitmap, rotationDegrees: Int): Text =
        suspendCancellableCoroutine { cont ->
            val image = InputImage.fromBitmap(bitmap, rotationDegrees)
            recognizer.process(image)
                .addOnSuccessListener { result ->
                    if (cont.isActive) cont.resume(result)
                }
                .addOnFailureListener { e ->
                    if (cont.isActive) cont.resumeWithException(e)
                }
        }
}
