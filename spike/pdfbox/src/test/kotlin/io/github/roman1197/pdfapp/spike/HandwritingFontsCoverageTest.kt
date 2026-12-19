package io.github.roman1197.pdfapp.spike

import io.github.roman1197.pdfapp.core.signatures.HandwritingFonts
import io.github.roman1197.pdfapp.core.signatures.Script
import java.awt.Font
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/** Checks the bundled font files themselves, not just what HandwritingFonts claims about them. */
class HandwritingFontsCoverageTest {
    private val dir = File(System.getProperty("fonts.dir") ?: error("fonts.dir not set"))

    private val samples = mapOf(
        Script.Latin to "Roman Smith",
        Script.Cyrillic to "Роман Смирнов ЁЖЩЪЫ ёжщъы",
        Script.Hebrew to "רומן אבגדהוזחטיכלמנסעפצקרשת ךםןףץ",
    )

    @Test
    fun everyFontCoversTheScriptsItClaims() {
        for (f in HandwritingFonts.files) {
            val file = File(dir, f.resource)
            assertTrue(file.isFile, "missing bundled font ${file.path}")
            val font = Font.createFont(Font.TRUETYPE_FONT, file)
            for (script in f.covers) {
                val text = samples.getValue(script).filterNot { it == ' ' }
                val missing = text.filterNot { font.canDisplay(it) }
                assertTrue(missing.isEmpty(), "${f.family} claims $script but lacks: $missing")
            }
        }
    }

    @Test
    fun everyStyleCanTypeHebrewRussianAndEnglishNames() {
        val fonts = HandwritingFonts.files.associateWith { Font.createFont(Font.TRUETYPE_FONT, File(dir, it.resource)) }
        for (style in HandwritingFonts.styles) for (text in samples.values) for (c in text.filterNot { it == ' ' }) {
            val file = style.fontFor(c)
            assertTrue(file != null && fonts.getValue(file).canDisplay(c), "style ${style.id} cannot draw '$c'")
        }
    }
}
