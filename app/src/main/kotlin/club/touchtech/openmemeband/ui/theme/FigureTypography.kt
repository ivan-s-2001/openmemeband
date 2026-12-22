package club.touchtech.openmemeband.ui.theme

/**
 * Bricolage Grotesque is a Latin display font; the bundled file has no Russian alphabet.
 * Keep numeric figures in that font and use the bundled UI font for words and units.
 * Ranges use UTF-16 indices, as Compose AnnotatedString does. Combining marks stay with
 * their letter run, and punctuation, spaces, and numeric formatting are left untouched.
 */
private val figureWords = Regex("""\p{L}[\p{L}\p{M}]*""")

internal fun figureWordRanges(text: String): List<IntRange> =
    figureWords.findAll(text).map { it.range }.toList()
