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
            return try { engine.getUTF8Text().orEmpty() } finally { engine.clear() }
        }
        return recognize(bitmap, script).text
    }

    fun suggest(bitmap: Bitmap, script: String): Rect? {
        val best = recognize(bitmap, script).textBlocks
            .mapNotNull { it.boundingBox }
            .filter { it.width() > bitmap.width / 8 }
            .maxByOrNull { it.width() * it.height() } ?: return null
        return Rect(best).apply {
            inset(-bitmap.width / 16, -bitmap.height / 12)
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
