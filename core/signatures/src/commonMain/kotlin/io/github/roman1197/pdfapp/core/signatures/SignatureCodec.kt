package io.github.roman1197.pdfapp.core.signatures

import kotlinx.serialization.json.Json

/** Signature <-> bytes, for the encrypted vault. The bytes are encrypted before they touch disk. */
object SignatureCodec {
    private val json = Json { ignoreUnknownKeys = true }

    fun encode(signature: Signature): ByteArray = json.encodeToString(Signature.serializer(), signature).encodeToByteArray()

    fun decode(bytes: ByteArray): Signature = json.decodeFromString(Signature.serializer(), bytes.decodeToString())
}

/** The tight box around all strokes, for cropping a drawn signature. */
fun SignatureContent.Drawn.bounds(): FloatArray? {
    val pts = strokes.flatMap { it.points }
    if (pts.isEmpty()) return null
    return floatArrayOf(pts.minOf { it.x }, pts.minOf { it.y }, pts.maxOf { it.x }, pts.maxOf { it.y })
}
