package club.touchtech.openmemeband.audit
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.os.SystemClock
import club.touchtech.openmemeband.ui.nutrition.LocalLabelOcr
import com.googlecode.tesseract.android.TessBaseAPI
import org.json.JSONObject
import java.io.File

/** Synthetic images only in disposable emulator. This source is never merged to main. */
class OcrAuditReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getStringExtra("fixture") ?: return
        if (!id.matches(Regex("[0-9]{3}"))) return
        val pending = goAsync()
        Thread {
            try {
                val bitmap = context.assets.open("ocr_audit/$id.png").use { BitmapFactory.decodeStream(it) }
                    ?: error("No fixture")
                try {
                    val root = File(context.noBackupFilesDir, "audit-baseline")
                    val data = File(root, "tessdata")
                    check(data.mkdirs() || data.isDirectory)
                    for (name in listOf("rus", "eng")) {
                        val target = File(data, "$name.traineddata")
                        if (!target.isFile) {
                            val path = if (name == "rus") "ocr_audit/baseline-rus.traineddata" else "label_ocr/tessdata/eng.traineddata"
                            context.assets.open(path).use { input -> target.outputStream().use { input.copyTo(it) } }
                        }
                    }
                    val start = SystemClock.elapsedRealtime()
                    val api = TessBaseAPI()
                    val old = try {
                        check(api.init(root.absolutePath, "rus+eng", TessBaseAPI.OEM_LSTM_ONLY))
                        api.setPageSegMode(TessBaseAPI.PageSegMode.PSM_AUTO)
                        api.setImage(bitmap)
                        parseNutritionLabel(api.getUTF8Text().orEmpty())
                    } finally { api.recycle() }
                    val mid = SystemClock.elapsedRealtime()
                    val current = LocalLabelOcr.recognize(context, bitmap)
                    val elapsed = SystemClock.elapsedRealtime() - mid
                    fun form(basis: String, kcal: Double?, protein: Double?, fat: Double?, carbs: Double?): JSONObject =
                        JSONObject().put("basis", basis).put("kcal", kcal ?: JSONObject.NULL)
                            .put("protein", protein ?: JSONObject.NULL).put("fat", fat ?: JSONObject.NULL).put("carbs", carbs ?: JSONObject.NULL)
                    val result = JSONObject().put("fixture", id)
                        .put("baseline", form(old.basis.name, old.values.kcal, old.values.protein, old.values.fat, old.values.carbs))
                        .put("candidate", current.reading.let { form(it.basis.name, it.values.kcal, it.values.protein, it.values.fat, it.values.carbs) })
                        .put("baselineMs", mid - start).put("candidateMs", elapsed)
                        .put("conflicts", current.conflicts)
                    File(context.filesDir, "ocr-audit-result.json").writeText(result.toString())
                    pending.setResultCode(1)
                    pending.setResultData("OK $id")
                } finally { bitmap.recycle() }
            } catch (e: Throwable) {
                pending.setResultCode(2)
                pending.setResultData(e.javaClass.simpleName + ": " + e.message)
            } finally { pending.finish() }
        }.start()
    }
}
