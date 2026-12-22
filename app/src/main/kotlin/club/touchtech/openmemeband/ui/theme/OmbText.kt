package club.touchtech.openmemeband.ui.theme

import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text as MaterialText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit

/**
 * The app's typography entry point for figure screens. Numeric portions keep the original
 * Bricolage face; word portions use explicitly bundled Nunito instead of the phone's
 * manufacturer-dependent Cyrillic fallback. Existing style, weight, tracking, size,
 * accessibility font scaling, wrapping, and semantics remain unchanged.
 */
@Composable
internal fun OmbText(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    fontSize: TextUnit = TextUnit.Unspecified,
    fontStyle: FontStyle? = null,
    fontWeight: FontWeight? = null,
    fontFamily: FontFamily? = null,
    letterSpacing: TextUnit = TextUnit.Unspecified,
    textDecoration: TextDecoration? = null,
    textAlign: TextAlign? = null,
    lineHeight: TextUnit = TextUnit.Unspecified,
    overflow: TextOverflow = TextOverflow.Clip,
    softWrap: Boolean = true,
    maxLines: Int = Int.MAX_VALUE,
    minLines: Int = 1,
    onTextLayout: (TextLayoutResult) -> Unit = {},
    style: TextStyle = LocalTextStyle.current,
) {
    val usesFigureFont = (fontFamily ?: style.fontFamily) == Bricolage
    // A caller asking for a bounded label must never render a cut-off half letter.
    // Numeric figures keep their existing behavior rather than masking a measurement.
    val effectiveOverflow = if (!usesFigureFont && overflow == TextOverflow.Clip && maxLines < Int.MAX_VALUE)
        TextOverflow.Ellipsis else overflow
    val wordRanges = remember(text, usesFigureFont) {
        if (usesFigureFont) figureWordRanges(text) else emptyList()
    }
    if (wordRanges.isEmpty()) {
        MaterialText(
            text = text, modifier = modifier, color = color, fontSize = fontSize, fontStyle = fontStyle,
            fontWeight = fontWeight, fontFamily = fontFamily, letterSpacing = letterSpacing,
            textDecoration = textDecoration, textAlign = textAlign, lineHeight = lineHeight,
            overflow = effectiveOverflow, softWrap = softWrap, maxLines = maxLines, minLines = minLines,
            onTextLayout = onTextLayout, style = style,
        )
    } else {
        val attributed = remember(text, wordRanges) {
            AnnotatedString(
                text,
                spanStyles = wordRanges.map { AnnotatedString.Range(SpanStyle(fontFamily = Nunito), it.first, it.last + 1) },
            )
        }
        MaterialText(
            text = attributed, modifier = modifier, color = color, fontSize = fontSize, fontStyle = fontStyle,
            fontWeight = fontWeight, fontFamily = fontFamily, letterSpacing = letterSpacing,
            textDecoration = textDecoration, textAlign = textAlign, lineHeight = lineHeight,
            overflow = effectiveOverflow, softWrap = softWrap, maxLines = maxLines, minLines = minLines,
            onTextLayout = onTextLayout, style = style,
        )
    }
}
