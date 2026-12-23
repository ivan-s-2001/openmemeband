package club.touchtech.openmemeband.ui.nutrition

import android.content.Context
import android.graphics.Bitmap
import com.googlecode.tesseract.android.TessBaseAPI
import java.io.File
import java.security.MessageDigest

/** Only language model weights are written to private storage. Images and OCR text stay in memory. */
internal object LocalLabelOcr {
    private val lock = Any()
    private val models = mapOf(
        "eng" to "7d4322bd2a7749724879683fc3912cb542f19906c83bcc1a52132556427170b2",
        "rus" to "e16e5e036cce1d9ec2b00063cf8b54472625b9e14d893a169e2b0dedeb4df225",
    )

    fun recognize(context: Context, image: Bitmap): String = synchronized(lock) {
        val root = File(context.noBackupFilesDir, "label-ocr-v1")
        val data = File(root, "tessdata")
        check(data.mkdirs() || data.isDirectory)
        fun digest(file: File) = MessageDigest.getInstance("SHA-256").digest(file.readBytes()).joinToString("") { "%02x".format(it.toInt() and 0xff) }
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
        val api = TessBaseAPI()
        try {
            check(api.init(root.absolutePath, "rus+eng", TessBaseAPI.OEM_LSTM_ONLY))
            api.setPageSegMode(TessBaseAPI.PageSegMode.PSM_AUTO)
            api.setImage(image)
            api.getUTF8Text().orEmpty().take(12_000)
        } finally { api.recycle() }
    }
}
