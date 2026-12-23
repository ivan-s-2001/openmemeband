package club.touchtech.openmemeband.ui.nutrition

import android.content.Context
import android.graphics.Bitmap
import com.googlecode.tesseract.android.TessBaseAPI
import java.io.File
import java.security.MessageDigest
import kotlin.math.roundToInt

/** Only language model weights are written to private storage. Images and OCR text stay in memory. */
internal object LocalLabelOcr {
    private val lock = Any()
    private const val MAX_SIDE = 1800
    private const val BUDGET_NS = 10_000_000_000L
    private val models = mapOf(
        "eng" to "7d4322bd2a7749724879683fc3912cb542f19906c83bcc1a52132556427170b2",
        "rus" to "6fd09dd8edcdd94b93fe103874d6d6f82fcf41c9556d4206faeac2f428b3a236",
    )

    fun recognize(context: Context, image: Bitmap, isActive: () -> Boolean = { true }): LabelOcrResult = synchronized(lock) {
        if (!isActive()) return@synchronized mergeLabelPasses(emptyList())
        val root = File(context.noBackupFilesDir, "label-ocr-v1")
        val data = File(root, "tessdata")
        check(data.mkdirs() || data.isDirectory)
        fun digest(file: File): String {
            val hash = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buffer = ByteArray(32 * 1024)
                while (true) {
                    val bytes = input.read(buffer)
                    if (bytes < 0) break
                    hash.update(buffer, 0, bytes)
                }
            }
            return hash.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
        }
        for ((language, sha) in models) {
            val model = File(data, "$language.traineddata")
            if (!model.isFile || digest(model) != sha) {
                val temp = File(data, "$language.tmp")
                try {
                    context.assets.open("label_ocr/tessdata/$language.traineddata").use { input ->
                        temp.outputStream().use { output -> input.copyTo(output) }
                    }
                    check(digest(temp) == sha)
                    check(temp.renameTo(model))
                } finally { temp.delete() }
            }
        }
        val scale = (MAX_SIDE.toFloat() / maxOf(image.width, image.height)).coerceAtMost(1f)
        val bounded = if (scale < 1f) Bitmap.createScaledBitmap(image, (image.width * scale).roundToInt().coerceAtLeast(1),
            (image.height * scale).roundToInt().coerceAtLeast(1), true) else image
        val deadline = System.nanoTime() + BUDGET_NS
        var interrupted = false
        lateinit var api: TessBaseAPI
        // getHOCRText supports cancellation via this callback; getUTF8Text alone does not.
        api = TessBaseAPI {
            if (!isActive() || System.nanoTime() >= deadline) {
                interrupted = true
                api.stop()
            }
        }
        try {
            check(api.init(root.absolutePath, "rus+eng", TessBaseAPI.OEM_LSTM_ONLY))
            val texts = mutableListOf<String>()
            val rawTexts = mutableListOf<String>()

            // Sparse/adaptive processing discovers faint text, but only accept complete lines
            // where every word (including the digits) passes a conservative confidence gate.
            fun confidentLines(): String {
                val iterator = api.resultIterator ?: return ""
                val lines = mutableListOf<String>()
                val words = mutableListOf<String>()
                var minimum = 100f
                fun finishLine() {
                    if (words.isNotEmpty() && minimum >= 85f) lines += words.joinToString(" ")
                    words.clear()
                    minimum = 100f
                }
                try {
                    iterator.begin()
                    do {
                        if (iterator.isAtBeginningOf(TessBaseAPI.PageIteratorLevel.RIL_TEXTLINE)) finishLine()
                        val word = iterator.getUTF8Text(TessBaseAPI.PageIteratorLevel.RIL_WORD)?.trim().orEmpty()
                        if (word.isNotEmpty()) {
                            minimum = minOf(minimum, iterator.confidence(TessBaseAPI.PageIteratorLevel.RIL_WORD))
                            words += word
                        }
                    } while (iterator.next(TessBaseAPI.PageIteratorLevel.RIL_WORD))
                    finishLine()
                } finally { iterator.delete() }
                return lines.joinToString("\n").take(12_000)
            }
            fun canContinue() = isActive() && !interrupted && System.nanoTime() < deadline
            fun read(bitmap: Bitmap, mode: Int, confidentOnly: Boolean = false) {
                if (!canContinue()) return
                api.clear()
                api.setPageSegMode(mode)
                api.setImage(bitmap)
                api.getHOCRText(0)
                if (canContinue()) {
                    val raw = api.getUTF8Text().orEmpty().take(12_000)
                    if (raw.isNotBlank()) {
                        rawTexts += raw
                        texts += if (confidentOnly) confidentLines() else raw
                    } else texts += ""
                }
            }
            read(bounded, TessBaseAPI.PageSegMode.PSM_AUTO)
            if (canContinue()) {
                val pixels = IntArray(bounded.width * bounded.height)
                bounded.getPixels(pixels, 0, bounded.width, 0, 0, bounded.width, bounded.height)
                fun prepared(adaptive: Boolean, mode: Int) {
                    if (!canContinue()) return
                    val raster = prepareLabelRaster(bounded.width, bounded.height, pixels, adaptive)
                    val bitmap = Bitmap.createBitmap(raster.pixels, raster.width, raster.height, Bitmap.Config.ARGB_8888)
                    try { read(bitmap, mode, confidentOnly = adaptive) } finally { bitmap.recycle() }
                }
                prepared(false, TessBaseAPI.PageSegMode.PSM_SINGLE_BLOCK)
                val combined = mergeLabelPasses(texts)
                val values = combined.reading.values
                if (combined.reading.basis !in setOf(LabelBasis.MULTIPLE, LabelBasis.PER_100_MILLILITERS) &&
                    (combined.reading.basis == LabelBasis.UNSPECIFIED || listOf(values.kcal, values.protein, values.fat, values.carbs).any { it == null })) {
                    prepared(true, TessBaseAPI.PageSegMode.PSM_SPARSE_TEXT)
                }
            }
            mergeLabelPasses(texts).copy(raw = rawTexts.distinct().joinToString("\n\n────────\n\n").take(24_000))
        } finally {
            api.recycle()
            if (bounded !== image) bounded.recycle()
        }
    }
}
