package io.github.roman1197.pdfapp.platform

import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import io.github.roman1197.pdfapp.core.signatures.SIGNATURE_DIR
import io.github.roman1197.pdfapp.core.signatures.Signature
import io.github.roman1197.pdfapp.core.signatures.SignatureCodec
import io.github.roman1197.pdfapp.core.signatures.SignatureVault
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlin.math.max

/**
 * Signatures as AES-256-GCM files in filesDir/signatures, with a non-exportable Android Keystore key
 * (StrongBox where the phone has it). The folder is excluded from backups (res/xml rules), and the key
 * can't leave the device anyway.
 */
class AndroidSignatureVault(private val context: Context) : SignatureVault {
    private val dir = File(context.filesDir, SIGNATURE_DIR).apply { mkdirs() }
    private val alias = "signature-vault-v1"

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(alias, null) as? SecretKey)?.let { return it }
        fun generate(strongBox: Boolean): SecretKey {
            val spec = KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .apply { if (strongBox && Build.VERSION.SDK_INT >= 28) setIsStrongBoxBacked(true) }
                .build()
            return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
                init(spec)
                generateKey()
            }
        }
        val hasStrongBox = Build.VERSION.SDK_INT >= 28 &&
            context.packageManager.hasSystemFeature(PackageManager.FEATURE_STRONGBOX_KEYSTORE)
        return if (hasStrongBox) runCatching { generate(true) }.getOrElse { generate(false) } else generate(false)
    }

    private fun encrypt(plain: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
        val iv = cipher.iv
        return byteArrayOf(iv.size.toByte()) + iv + cipher.doFinal(plain)
    }

    private fun decrypt(data: ByteArray): ByteArray {
        val ivLen = data[0].toInt()
        val iv = data.copyOfRange(1, 1 + ivLen)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, iv)) }
        return cipher.doFinal(data, 1 + ivLen, data.size - 1 - ivLen)
    }

    private fun fileFor(id: String) = File(dir, "${id.filter { it.isLetterOrDigit() }}.sig")

    override suspend fun list(): List<Signature> = withContext(Dispatchers.IO) {
        dir.listFiles { f -> f.name.endsWith(".sig") }.orEmpty().mapNotNull { f ->
            runCatching { SignatureCodec.decode(decrypt(f.readBytes())) }.getOrNull()
        }
    }

    override suspend fun save(signature: Signature) = withContext(Dispatchers.IO) {
        val target = fileFor(signature.id)
        val tmp = File(dir, target.name + ".tmp")
        tmp.writeBytes(encrypt(SignatureCodec.encode(signature)))
        tmp.renameTo(target)
        Unit
    }

    override suspend fun load(id: String): Signature? = withContext(Dispatchers.IO) {
        val f = fileFor(id)
        if (!f.isFile) null else runCatching { SignatureCodec.decode(decrypt(f.readBytes())) }.getOrNull()
    }

    override suspend fun delete(id: String) = withContext(Dispatchers.IO) {
        fileFor(id).delete()
        Unit
    }
}

/** Photo of a signature on paper → transparent PNG of the ink only, cropped to the ink. */
object SignaturePhoto {
    fun extractInk(bytes: ByteArray, maxSide: Int = 1600): ByteArray? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / sample > maxSide) sample *= 2
        val src = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: return null
        val w = src.width
        val h = src.height
        val px = IntArray(w * h)
        src.getPixels(px, 0, w, 0, 0, w, h)
        src.recycle()

        // Luminance; paper is the bright majority, ink is clearly darker than the paper's average.
        val lum = IntArray(px.size) { i ->
            val c = px[i]
            (Color.red(c) * 299 + Color.green(c) * 587 + Color.blue(c) * 114) / 1000
        }
        val mean = lum.average()
        val threshold = (mean * 0.72).toInt()
        val soft = 30
        var minX = w; var minY = h; var maxX = -1; var maxY = -1
        for (y in 0 until h) for (x in 0 until w) {
            val i = y * w + x
            val l = lum[i]
            val alpha = when {
                l <= threshold - soft -> 255
                l >= threshold -> 0
                else -> 255 * (threshold - l) / soft
            }
            if (alpha > 64) {
                if (x < minX) minX = x; if (x > maxX) maxX = x
                if (y < minY) minY = y; if (y > maxY) maxY = y
            }
            val c = px[i]
            px[i] = Color.argb(alpha, Color.red(c) / 2, Color.green(c) / 2, Color.blue(c) / 2)
        }
        if (maxX < 0) return null
        val pad = 8
        minX = (minX - pad).coerceAtLeast(0); minY = (minY - pad).coerceAtLeast(0)
        maxX = (maxX + pad).coerceAtMost(w - 1); maxY = (maxY + pad).coerceAtMost(h - 1)
        val out = Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
        val cropped = Bitmap.createBitmap(out, minX, minY, maxX - minX + 1, maxY - minY + 1)
        return ByteArrayOutputStream().also { cropped.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
    }
}
