package com.example.lanchat

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.nio.ByteBuffer
import java.util.Locale
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.PublicKey
import java.security.SecureRandom
import java.security.spec.ECGenParameterSpec
import java.security.spec.X509EncodedKeySpec
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.KeyGenerator
import javax.crypto.Mac
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Enkripsi pesan antar HP.
 * - Setiap sambungan membuat kunci sementara (ECDH P-256), jadi kunci sesi tidak pernah dikirim.
 * - Pesan dienkripsi AES-256-GCM dengan kunci sesi itu.
 * - Kode verifikasi 6 digit sama di kedua HP. Kalau dicocokkan, berarti tidak ada penyadap di tengah.
 * - Riwayat di HP disimpan terenkripsi dengan kunci di Android Keystore.
 */
object Crypto {
    private const val GCM_TAG_BITS = 128
    private const val DB_ALIAS = "lanchat_db_key"
    private val rng = SecureRandom()

    fun newKeyPair(): KeyPair {
        val g = KeyPairGenerator.getInstance("EC")
        g.initialize(ECGenParameterSpec("secp256r1"))
        return g.generateKeyPair()
    }

    fun encodePub(k: PublicKey): String = Base64.encodeToString(k.encoded, Base64.NO_WRAP)

    fun decodePub(s: String): PublicKey =
        KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(Base64.decode(s, Base64.NO_WRAP)))

    /** Kunci sesi dari ECDH, lalu HKDF-SHA256. Hanya kedua HP yang bisa menghitungnya. */
    fun sessionKey(mine: KeyPair, peer: PublicKey): SecretKey {
        val ka = KeyAgreement.getInstance("ECDH")
        ka.init(mine.private)
        ka.doPhase(peer, true)
        val secret = ka.generateSecret()
        val prk = hmac(ByteArray(32), secret)
        val okm = hmac(prk, "lanchat-session-v1".toByteArray(Charsets.UTF_8) + byteArrayOf(1)).copyOf(32)
        return SecretKeySpec(okm, "AES")
    }

    /** Kode 6 digit yang sama di kedua HP, format "123 456". */
    fun verifyCode(a: PublicKey, b: PublicKey): String {
        val sa = encodePub(a)
        val sb = encodePub(b)
        val first = if (sa <= sb) sa else sb
        val second = if (sa <= sb) sb else sa
        val d = MessageDigest.getInstance("SHA-256").digest("$first|$second".toByteArray(Charsets.UTF_8))
        val n = (ByteBuffer.wrap(d).int and 0x7FFFFFFF) % 1000000
        return String.format(Locale.ROOT, "%03d %03d", n / 1000, n % 1000)
    }

    /** Satu baris terenkripsi: E|iv|ciphertext */
    fun seal(key: SecretKey, plain: String): String {
        val iv = ByteArray(12)
        rng.nextBytes(iv)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        val ct = c.doFinal(plain.toByteArray(Charsets.UTF_8))
        return "E|" + Base64.encodeToString(iv, Base64.NO_WRAP) + "|" + Base64.encodeToString(ct, Base64.NO_WRAP)
    }

    /** Null bila rusak atau tidak bisa didekripsi. */
    fun open(key: SecretKey, line: String): String? {
        val p = line.split("|")
        if (p.size != 3 || p[0] != "E") return null
        return try {
            val iv = Base64.decode(p[1], Base64.NO_WRAP)
            val ct = Base64.decode(p[2], Base64.NO_WRAP)
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
            String(c.doFinal(ct), Charsets.UTF_8)
        } catch (e: Exception) {
            null
        }
    }

    // ---------- Penyimpanan lokal terenkripsi ----------
    private fun dbKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore")
        ks.load(null)
        (ks.getEntry(DB_ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        kg.init(
            KeyGenParameterSpec.Builder(
                DB_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return kg.generateKey()
    }

    /** Hasil: 12 byte IV + ciphertext. */
    fun sealLocal(plain: ByteArray): ByteArray {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, dbKey())
        val iv = c.iv
        return iv + c.doFinal(plain)
    }

    fun openLocal(data: ByteArray): ByteArray? = try {
        val iv = data.copyOfRange(0, 12)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, dbKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
        c.doFinal(data.copyOfRange(12, data.size))
    } catch (e: Exception) {
        null
    }

    private fun hmac(key: ByteArray, data: ByteArray): ByteArray {
        val m = Mac.getInstance("HmacSHA256")
        m.init(SecretKeySpec(key, "HmacSHA256"))
        return m.doFinal(data)
    }
}
