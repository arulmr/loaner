package com.arulm.loaner

import org.json.JSONObject
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/** A passphrase is supplied at each app launch; only salt, nonce and ciphertext are persisted. */
object PersonalVault {
    private const val ITERATIONS = 210_000
    private val random = SecureRandom()

    fun encrypt(plain: String, passphrase: String): String {
        require(passphrase.length >= 8) { "Use at least 8 characters for the personal-loan key" }
        val salt = ByteArray(16).also(random::nextBytes)
        val nonce = ByteArray(12).also(random::nextBytes)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key(passphrase, salt), GCMParameterSpec(128, nonce))
        val encoded = Base64.getEncoder()
        return JSONObject().put("vaultVersion", 1).put("salt", encoded.encodeToString(salt))
            .put("nonce", encoded.encodeToString(nonce))
            .put("ciphertext", encoded.encodeToString(cipher.doFinal(plain.toByteArray(Charsets.UTF_8)))).toString()
    }

    fun decrypt(blob: String, passphrase: String): String {
        val root = JSONObject(blob)
        require(root.getInt("vaultVersion") == 1) { "Unsupported personal-loan encryption version" }
        val decoder = Base64.getDecoder()
        val salt = decoder.decode(root.getString("salt"))
        val nonce = decoder.decode(root.getString("nonce"))
        require(salt.size == 16 && nonce.size == 12) { "Invalid personal-loan encryption header" }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(passphrase, salt), GCMParameterSpec(128, nonce))
        return String(cipher.doFinal(decoder.decode(root.getString("ciphertext"))), Charsets.UTF_8)
    }

    private fun key(passphrase: String, salt: ByteArray): SecretKeySpec {
        val spec = PBEKeySpec(passphrase.toCharArray(), salt, ITERATIONS, 256)
        return try {
            SecretKeySpec(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded, "AES")
        } finally { spec.clearPassword() }
    }
}
