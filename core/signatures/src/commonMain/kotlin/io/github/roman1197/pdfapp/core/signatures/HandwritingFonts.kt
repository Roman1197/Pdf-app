package io.github.roman1197.pdfapp.core.signatures

enum class Script { Latin, Cyrillic, Hebrew }

/** One bundled font file (OFL, from Google Fonts) and the scripts it really covers. */
data class FontFile(val resource: String, val family: String, val covers: Set<Script>)

/**
 * A style the person picks on the "Type" tab. A style is a list of fonts tried in order for each
 * character, so a Latin/Cyrillic script font can be paired with a Hebrew handwriting font and a
 * name like "Роман / רומן" still renders in handwriting, never in a fallback system font.
 */
data class HandwritingStyle(val id: String, val label: String, val fonts: List<FontFile>) {
    val covers: Set<Script> get() = fonts.flatMap { it.covers }.toSet()

    /** The font to use for [c], or null if no font in the style covers its script. */
    fun fontFor(c: Char): FontFile? {
        val script = scriptOf(c) ?: return fonts.first()
        return fonts.firstOrNull { script in it.covers }
    }
}

object HandwritingFonts {
    val AmaticBold = FontFile("amatic_sc_bold.ttf", "Amatic SC", setOf(Script.Latin, Script.Cyrillic, Script.Hebrew))
    val Caveat = FontFile("caveat.ttf", "Caveat", setOf(Script.Latin, Script.Cyrillic))
    val MarckScript = FontFile("marck_script.ttf", "Marck Script", setOf(Script.Latin, Script.Cyrillic))
    val GveretLevin = FontFile("gveret_levin.ttf", "Gveret Levin", setOf(Script.Hebrew))

    /** Every style covers Latin, Cyrillic and Hebrew; HandwritingFontsCoverageTest checks the real files. */
    val styles: List<HandwritingStyle> = listOf(
        HandwritingStyle("casual", "Casual", listOf(Caveat, GveretLevin)),
        HandwritingStyle("script", "Script", listOf(MarckScript, GveretLevin)),
        HandwritingStyle("marker", "Marker", listOf(AmaticBold)),
    )

    val files: List<FontFile> = listOf(AmaticBold, Caveat, MarckScript, GveretLevin)

    fun style(id: String): HandwritingStyle = styles.firstOrNull { it.id == id } ?: styles.first()
}

/** Script of a letter; null for digits, spaces and punctuation, which any font can draw. */
fun scriptOf(c: Char): Script? = when (c) {
    in '\u0590'..'\u05FF', in '\uFB1D'..'\uFB4F' -> Script.Hebrew
    in '\u0400'..'\u04FF', in '\u0500'..'\u052F' -> Script.Cyrillic
    in 'A'..'Z', in 'a'..'z', in '\u00C0'..'\u024F' -> Script.Latin
    else -> null
}
