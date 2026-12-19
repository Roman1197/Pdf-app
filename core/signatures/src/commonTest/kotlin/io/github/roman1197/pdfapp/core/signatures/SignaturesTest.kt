package io.github.roman1197.pdfapp.core.signatures

import kotlinx.serialization.json.Json
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SignaturesTest {
    @Test
    fun everyStyleCoversLatinCyrillicAndHebrew() {
        for (style in HandwritingFonts.styles) {
            assertEquals(Script.entries.toSet(), style.covers, style.id)
            for (c in "Roman Роман רומן") {
                assertTrue(scriptOf(c) == null || style.fontFor(c) != null, "${style.id} has no font for '$c'")
            }
        }
    }

    @Test
    fun hebrewGoesToTheHebrewFont() {
        val casual = HandwritingFonts.style("casual")
        assertEquals(HandwritingFonts.GveretLevin, casual.fontFor('ר'))
        assertEquals(HandwritingFonts.Caveat, casual.fontFor('Р'))
        assertEquals(HandwritingFonts.Caveat, casual.fontFor('R'))
    }

    @Test
    fun smoothingPassesThroughCapturedPoints() {
        val pts = listOf(InkPoint(0f, 0f), InkPoint(10f, 5f), InkPoint(20f, 0f), InkPoint(30f, 10f))
        val smooth = StrokeSmoothing.catmullRom(pts, samplesPerSegment = 4)
        assertEquals(3 * 4 + 1, smooth.size)
        for ((i, p) in pts.withIndex()) {
            val q = smooth[i * 4]
            assertTrue(abs(q.x - p.x) < 1e-4 && abs(q.y - p.y) < 1e-4, "point $i")
        }
    }

    @Test
    fun signatureRoundTripsAsJson() {
        val sig = Signature(
            id = "s1", name = "Main", kind = SignatureKind.Signature,
            content = SignatureContent.Drawn(listOf(Stroke(listOf(InkPoint(1f, 2f, 0.5f, 10)))), 300f, 100f),
            isDefault = true,
        )
        val json = Json.encodeToString(Signature.serializer(), sig)
        assertEquals(sig, Json.decodeFromString(Signature.serializer(), json))
    }
}

class SignatureCodecTest {
    @Test
    fun codecRoundTripsEveryKind() {
        val all = listOf(
            Signature("a", "Drawn", SignatureKind.Signature, SignatureContent.Drawn(listOf(Stroke(listOf(InkPoint(1f, 2f)))), 10f, 5f)),
            Signature("b", "Photo", SignatureKind.Initials, SignatureContent.Photo(byteArrayOf(9, 8, 7))),
            Signature("c", "Typed", SignatureKind.Signature, SignatureContent.Typed("רומן Роман", "casual"), isDefault = true),
        )
        for (s in all) assertEquals(s, SignatureCodec.decode(SignatureCodec.encode(s)))
    }

    @Test
    fun drawnBounds() {
        val d = SignatureContent.Drawn(listOf(Stroke(listOf(InkPoint(5f, 7f), InkPoint(20f, 3f)))), 100f, 50f)
        assertEquals(listOf(5f, 3f, 20f, 7f), d.bounds()!!.toList())
    }
}
