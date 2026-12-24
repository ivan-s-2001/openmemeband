package club.touchtech.openmemeband.ui.recap

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.content.res.ResourcesCompat
import club.touchtech.openmemeband.R
import club.touchtech.openmemeband.recap.RecapCard
import club.touchtech.openmemeband.recap.RecapFormat
import club.touchtech.openmemeband.recap.RecapSection
import java.io.File
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal data class RecapPalette(val background: Int, val panel: Int, val text: Int, val secondary: Int, val accent: Int, val onAccent: Int)

/** Draw only explicit share-card data, never a screenshot with profile or notification details. */
internal fun renderRecapCard(context: Context, card: RecapCard, date: String, brand: String, index: Int, total: Int,
    format: RecapFormat, palette: RecapPalette, preview: Boolean = false): Bitmap {
    val scale = if (preview) 0.5f else 1f
    val bitmap = Bitmap.createBitmap((format.width * scale).toInt(), (format.height * scale).toInt(), Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    canvas.scale(scale, scale)
    val h = format.height.toFloat()
    val story = format == RecapFormat.STORY
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    val regular = ResourcesCompat.getFont(context, R.font.nunito) ?: Typeface.DEFAULT
    val bold = Typeface.create(regular, Typeface.BOLD)
    val heading = ResourcesCompat.getFont(context, R.font.bricolage_grotesque) ?: bold
    val margin = 72f
    val right = 1080f - margin
    val width = (right - margin).toInt()
    fun rect(x: Float, y: Float, r: Float, bottom: Float, radius: Float, color: Int) {
        paint.color = color
        canvas.drawRoundRect(x, y, r, bottom, radius, radius, paint)
    }
    fun oneLine(text: String, x: Float, baseline: Float, size: Float, available: Float, color: Int, type: Typeface = bold) {
        paint.typeface = type
        paint.textSize = size
        paint.color = color
        val measured = paint.measureText(text)
        if (measured > available) paint.textSize = size * available / measured
        canvas.drawText(text, x, baseline, paint)
    }
    fun wrapped(text: String, x: Float, y: Float, maxWidth: Int, maxHeight: Int, size: Float, color: Int, type: Typeface = regular) {
        val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = size; this.color = color; typeface = type }
        fun layout() = StaticLayout.Builder.obtain(text, 0, text.length, tp, maxWidth)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL).setIncludePad(false).build()
        var layout = layout()
        while (layout.height > maxHeight && tp.textSize > 24f) {
            tp.textSize -= 2f
            layout = layout()
        }
        canvas.save()
        canvas.translate(x, y)
        layout.draw(canvas)
        canvas.restore()
    }
    canvas.drawColor(palette.background)
    oneLine(brand, margin, 104f, 35f, 690f, palette.secondary)
    oneLine("${index + 1} / $total", right - 148, 104f, 33f, 148f, palette.secondary)
    wrapped(date, margin, 139f, width, 66, 34f, palette.secondary)
    wrapped(card.title, margin, 208f, width, if (story) 120 else 88, if (story) 74f else 62f, palette.text, heading)

    val heroTop = if (story) 342f else 315f
    val heroBottom = if (story) 900f else 720f
    rect(margin, heroTop, right, heroBottom, 58f, palette.accent)
    // Restrained decoration lives inside the accent tile, never in front of labels.
    canvas.save()
    canvas.clipRect(RectF(margin + 18, heroTop + 18, right - 18, heroBottom - 18))
    paint.color = palette.onAccent
    paint.alpha = 12
    paint.style = Paint.Style.STROKE
    paint.strokeWidth = 3f
    repeat(4) { circle -> canvas.drawCircle(right - 115, heroTop + 95, 55f + circle * 51f, paint) }
    paint.style = Paint.Style.FILL
    paint.alpha = 255
    canvas.restore()
    val icon = when (card.section) {
        RecapSection.OVERVIEW -> R.drawable.ic_star
        RecapSection.NUTRITION -> R.drawable.ic_restaurant
        RecapSection.TRAINING -> R.drawable.ic_fitness_center
        RecapSection.ACTIVITY -> R.drawable.ic_directions_walk
        RecapSection.BODY -> R.drawable.ic_scale
    }
    ContextCompat.getDrawable(context, icon)?.mutate()?.let { artwork ->
        artwork.setTint(palette.onAccent)
        artwork.alpha = 72
        val x = (right - 177).toInt()
        val y = (heroTop + 40).toInt()
        artwork.setBounds(x, y, x + 104, y + 104)
        artwork.draw(canvas)
    }
    val heroX = margin + 54f
    val heroWidth = width - 108f
    oneLine(card.hero.value, heroX, heroTop + if (story) 280 else 210, if (story) 204f else 172f, heroWidth, palette.onAccent, heading)
    wrapped(card.hero.label, heroX, heroTop + if (story) 326 else 252, heroWidth.toInt(), if (story) 132 else 104,
        if (story) 48f else 42f, palette.onAccent, bold)

    val metricTop = heroBottom + 30f
    val footer = h - 96f
    val rowHeight = if (card.stats.isEmpty()) 0f else ((footer - metricTop - 34f) / card.stats.size).coerceAtMost(if (story) 214f else 164f)
    card.stats.forEachIndexed { i, stat ->
        val y = metricTop + i * rowHeight
        rect(margin, y, right, y + rowHeight - 14f, 32f, palette.panel)
        oneLine(stat.value, margin + 34, y + rowHeight * 0.52f, 65f, width - 68f, palette.text, heading)
        wrapped(stat.label, margin + 34, y + rowHeight * 0.56f, width - 68, (rowHeight * 0.38f).toInt(), 30f, palette.secondary)
    }
    oneLine(context.getString(R.string.recap_footer), margin, footer, 31f, width.toFloat(), palette.secondary, regular)
    return bitmap
}

internal suspend fun shareRecap(context: Context, cards: List<RecapCard>, date: String, brand: String, format: RecapFormat,
    palettes: Map<RecapSection, RecapPalette>, all: Boolean, selected: Int) {
    require(cards.isNotEmpty())
    val indexes = if (all) cards.indices.toList() else listOf(selected.coerceIn(cards.indices))
    val files = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "shared/recap").apply { mkdirs() }
        val cutoff = System.currentTimeMillis() - 172_800_000L
        dir.listFiles()?.filter { it.lastModified() < cutoff }?.forEach { it.delete() }
        val prefix = UUID.randomUUID().toString().take(12)
        indexes.map { index ->
            val card = cards[index]
            val bitmap = renderRecapCard(context, card, date, brand, index, cards.size, format, palettes.getValue(card.section))
            try {
                File(dir, "recap-$prefix-${index + 1}.png").apply {
                    outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
                }
            } finally { bitmap.recycle() }
        }
    }
    val uris = ArrayList(files.map { FileProvider.getUriForFile(context, "${context.packageName}.files", it) })
    val send = if (uris.size == 1) Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris.first())
    else Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
    send.type = "image/png"
    send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    send.clipData = ClipData.newUri(context.contentResolver, "Recap", uris.first()).apply {
        uris.drop(1).forEach { addItem(ClipData.Item(it)) }
    }
    context.startActivity(Intent.createChooser(send, context.getString(R.string.recap_share)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}
