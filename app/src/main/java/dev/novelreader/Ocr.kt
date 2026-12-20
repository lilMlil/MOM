package dev.novelreader

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Rect
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import com.google.mlkit.vision.text.japanese.JapaneseTextRecognizerOptions
import com.google.mlkit.vision.text.korean.KoreanTextRecognizerOptions
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.googlecode.tesseract.android.TessBaseAPI
import java.io.File

// Confined to a single worker, including disposal after the final request.
class Ocr(private val context: Context) {
    private val clients = mutableMapOf<String, TextRecognizer>()
    private var russian: TessBaseAPI? = null

    fun read(bitmap: Bitmap, script: String): String {
        if (script == "Cyrillic") {
            val engine = russian ?: initRussian().also { russian = it }
            engine.setImage(bitmap)
            return try { mergeLines(engine.getUTF8Text().orEmpty()) } finally { engine.clear() }
        }
        return paragraphs(recognize(bitmap, script).textBlocks.mapNotNull { block ->
            block.boundingBox?.let { Fragment(Block(it.left, it.top, it.right, it.bottom), block.text) }
        })
    }

    fun suggest(bitmap: Bitmap, script: String): Rect? {
        // The caller supplies only the lower 60%. Latin locates Cyrillic
        // glyphs geometrically, while the actual transcription uses Tesseract.
        val blocks = recognize(bitmap, script).textBlocks.mapNotNull { block ->
            block.boundingBox?.let { Block(it.left, it.top, it.right, it.bottom) }
        }.filter { it.height > 0 && it.right > it.left }
        android.util.Log.d("NovelReader", "Detection: ${blocks.size} usable ML Kit blocks in lower 60%")
        val best = largestCluster(blocks) ?: return null
        return Rect(best.left, best.top, best.right, best.bottom).apply {
            inset(-bitmap.width / 40, -bitmap.height / 24)
            if (!intersect(0, 0, bitmap.width, bitmap.height)) return null
        }
    }

    private fun recognize(bitmap: Bitmap, script: String): com.google.mlkit.vision.text.Text {
        val client = clients.getOrPut(script) {
            when (script) {
                "Japanese" -> TextRecognition.getClient(JapaneseTextRecognizerOptions.Builder().build())
                "Chinese" -> TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
                "Korean" -> TextRecognition.getClient(KoreanTextRecognizerOptions.Builder().build())
                else -> TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
            }
        }
        return Tasks.await(client.process(InputImage.fromBitmap(bitmap, 0)))
    }

    private fun initRussian(): TessBaseAPI {
        val data = File(context.filesDir, "tessdata/rus.traineddata")
        data.parentFile!!.mkdirs()
        context.assets.open(data.name).use { input ->
            data.outputStream().use { input.copyTo(it) }
        }
        return TessBaseAPI().apply {
            check(init(context.filesDir.path, "rus"))
            setPageSegMode(TessBaseAPI.PageSegMode.PSM_SINGLE_BLOCK)
        }
    }

    fun close() {
        clients.values.forEach { it.close() }
        russian?.recycle()
    }
}
