package io.github.roman1197.pdfapp.core.signatures

import kotlinx.serialization.Serializable

@Serializable
enum class SignatureKind { Signature, Initials }

/** One captured point: position in the drawing pad's own units, pressure 0..1, time in ms. */
@Serializable
data class InkPoint(val x: Float, val y: Float, val pressure: Float = 1f, val t: Long = 0)

@Serializable
data class Stroke(val points: List<InkPoint>)

/** How the signature was made. Kept as vectors where possible so it stays sharp and recolourable. */
@Serializable
sealed interface SignatureContent {
    @Serializable
    data class Drawn(val strokes: List<Stroke>, val width: Float, val height: Float) : SignatureContent

    /** A photo of a signature on paper, background removed: transparent PNG bytes. */
    @Serializable
    data class Photo(val png: ByteArray) : SignatureContent {
        override fun equals(other: Any?) = other is Photo && other.png.contentEquals(png)
        override fun hashCode() = png.contentHashCode()
    }

    @Serializable
    data class Typed(val text: String, val styleId: String) : SignatureContent
}

@Serializable
data class Signature(
    val id: String,
    val name: String,
    val kind: SignatureKind,
    val content: SignatureContent,
    val inkArgb: Long = 0xFF1E3A8A,
    val isDefault: Boolean = false,
)

/**
 * Encrypted on-device storage for signatures.
 *
 * Implementations (M3): Android stores AES-256-GCM files in filesDir/signatures with a non-exportable
 * Android Keystore key; iOS stores AES-GCM (CryptoKit) files in Application Support with
 * NSFileProtectionComplete and a Keychain key (WhenUnlockedThisDeviceOnly).
 *
 * Signatures are excluded from backups on both platforms: Android through dataExtractionRules and
 * fullBackupContent (see androidApp/src/main/res/xml), iOS through isExcludedFromBackup on the
 * folder. The key is device-bound anyway, so a backed-up file could not be decrypted elsewhere.
 * Consequence: a new or reset phone starts with an empty signature library and the person draws
 * their signatures again. This is deliberate.
 */
interface SignatureVault {
    suspend fun list(): List<Signature>
    suspend fun save(signature: Signature)
    suspend fun load(id: String): Signature?
    suspend fun delete(id: String)
}

/** Folder (relative to private files) that holds the vault; the backup rules exclude exactly this. */
const val SIGNATURE_DIR = "signatures"
