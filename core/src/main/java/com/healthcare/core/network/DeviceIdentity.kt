package com.healthcare.core.network

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.bouncycastle.crypto.generators.Ed25519KeyPairGenerator
import org.bouncycastle.crypto.params.Ed25519KeyGenerationParameters
import org.bouncycastle.crypto.params.Ed25519PrivateKeyParameters
import org.bouncycastle.crypto.params.Ed25519PublicKeyParameters
import org.bouncycastle.crypto.signers.Ed25519Signer
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Account-less device identity.
 *
 * A software Ed25519 key pair is generated on first use. The 32 byte private
 * seed is encrypted with an AES-GCM key that never leaves the Android Keystore;
 * the public key and the server assigned device id are stored in SharedPreferences.
 */
class DeviceIdentity(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("device_identity", Context.MODE_PRIVATE)

    val deviceId: String? get() = prefs.getString(KEY_DEVICE_ID, null)
    val role: String? get() = prefs.getString(KEY_ROLE, null)
    val baseUrl: String? get() = prefs.getString(KEY_BASE_URL, null)

    fun saveServer(baseUrl: String) {
        prefs.edit().putString(KEY_BASE_URL, baseUrl.trimEnd('/')).apply()
    }

    fun saveRegistration(deviceId: String, role: String) {
        prefs.edit().putString(KEY_DEVICE_ID, deviceId).putString(KEY_ROLE, role).apply()
    }

    fun clearRegistration() {
        prefs.edit().remove(KEY_DEVICE_ID).remove(KEY_ROLE).apply()
    }

    /** Returns the Base64 encoded raw 32-byte Ed25519 public key, creating keys when needed. */
    fun publicKeyBase64(): String {
        val existing = prefs.getString(KEY_PUBLIC_KEY, null)
        if (existing != null) return existing
        ensureKeyPair()
        return prefs.getString(KEY_PUBLIC_KEY, null)!!
    }

    /** Registers this device with the server if not registered yet. Returns the device id. */
    fun ensureRegistered(api: ApiClient, role: String, name: String, platform: String = "android"): String {
        // Device IDs are issued per server. Switching the server URL invalidates
        // the previous registration, so register the same key again.
        if (baseUrl != api.baseUrl) {
            saveServer(api.baseUrl)
            clearRegistration()
        }
        deviceId?.let { if (this.role == role) return it }
        val pub = publicKeyBase64()
        val msg = registrationCanonical(role, platform, name, pub)
        val sig = signBase64(msg.toByteArray(Charsets.UTF_8))
        val resp = api.registerDevice(role, platform, name, pub, sig)
        saveRegistration(resp.deviceId, role)
        return resp.deviceId
    }

    fun signBase64(message: ByteArray): String {
        val seed = loadSeed()
        val signer = Ed25519Signer()
        signer.init(true, Ed25519PrivateKeyParameters(seed, 0))
        signer.update(message, 0, message.size)
        return Base64.encodeToString(signer.generateSignature(), Base64.NO_WRAP)
    }

    private fun ensureKeyPair() {
        val random = SecureRandom()
        val gen = Ed25519KeyPairGenerator()
        gen.init(Ed25519KeyGenerationParameters(random))
        val pair = gen.generateKeyPair()
        val pub = (pair.public as Ed25519PublicKeyParameters).encoded
        val priv = (pair.private as Ed25519PrivateKeyParameters).encoded
        val (cipherText, iv) = wrap(priv)
        prefs.edit()
            .putString(KEY_PUBLIC_KEY, Base64.encodeToString(pub, Base64.NO_WRAP))
            .putString(KEY_WRAPPED_SEED, Base64.encodeToString(cipherText, Base64.NO_WRAP))
            .putString(KEY_SEED_IV, Base64.encodeToString(iv, Base64.NO_WRAP))
            .apply()
    }

    private fun loadSeed(): ByteArray {
        val enc = prefs.getString(KEY_WRAPPED_SEED, null)
        if (enc == null) {
            ensureKeyPair()
            return loadSeed()
        }
        val iv = Base64.decode(prefs.getString(KEY_SEED_IV, null)!!, Base64.NO_WRAP)
        return unwrap(Base64.decode(enc, Base64.NO_WRAP), iv)
    }

    private fun aesKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(KEYSTORE_ALIAS, null) as? SecretKey)?.let { return it }
        val kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        kg.init(
            KeyGenParameterSpec.Builder(
                KEYSTORE_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return kg.generateKey()
    }

    private fun wrap(plain: ByteArray): Pair<ByteArray, ByteArray> {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, aesKey())
        return cipher.doFinal(plain) to cipher.iv
    }

    private fun unwrap(enc: ByteArray, iv: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, aesKey(), GCMParameterSpec(128, iv))
        return cipher.doFinal(enc)
    }

    companion object {
        private const val KEYSTORE_ALIAS = "healthcare_device_key_wrap"
        private const val KEY_PUBLIC_KEY = "public_key"
        private const val KEY_WRAPPED_SEED = "wrapped_seed"
        private const val KEY_SEED_IV = "seed_iv"
        private const val KEY_DEVICE_ID = "device_id"
        private const val KEY_ROLE = "role"
        private const val KEY_BASE_URL = "base_url"

        fun registrationCanonical(role: String, platform: String, name: String, publicKeyB64: String): String =
            "register\n$role\n$platform\n$name\n$publicKeyB64"

        fun requestCanonical(method: String, path: String, body: ByteArray, timestamp: String, nonce: String): ByteArray {
            val digest = java.security.MessageDigest.getInstance("SHA-256").digest(body)
            val hex = digest.joinToString("") { "%02x".format(it) }
            return "${method.uppercase()}\n$path\n$hex\n$timestamp\n$nonce".toByteArray(Charsets.UTF_8)
        }

        fun randomNonce(): String {
            val b = ByteArray(16)
            SecureRandom().nextBytes(b)
            return b.joinToString("") { "%02x".format(it) }
        }
    }
}
