package com.ryderdavid.pilauncher.pi

import android.app.Activity
import android.content.SharedPreferences
import android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_STRONG
import android.hardware.biometrics.BiometricPrompt
import android.os.CancellationSignal
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.core.content.edit
import kotlinx.coroutines.suspendCancellableCoroutine
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlin.coroutines.resume

/** Keeps the connection to the Mac. The token is encrypted with a key that never leaves the phone's secure hardware. */
interface Links {
    fun load(): Link?
    fun save(link: Link)
    fun forget()
    /** Stays the same until the app is removed, so the Mac recognises a retry. */
    val install: String
}

/** Encrypts with a key that never leaves the phone's secure hardware. */
private object Sealed {
    private const val STORE = "AndroidKeyStore"
    private const val NAME = "link"
    private const val CIPHER = "AES/GCM/NoPadding"
    private fun key(): SecretKey {
        val store = KeyStore.getInstance(STORE).apply { load(null) }
        (store.getKey(NAME, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, STORE).apply {
            init(KeyGenParameterSpec.Builder(NAME, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        }.generateKey()
    }
    fun close(text: String): String = Base64.encodeToString(Cipher.getInstance(CIPHER).run { init(Cipher.ENCRYPT_MODE, key()); iv + doFinal(text.toByteArray()) }, Base64.NO_WRAP)
    fun open(sealed: String): String = Base64.decode(sealed, Base64.NO_WRAP).let { bytes -> String(Cipher.getInstance(CIPHER).run { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes, 0, 12)); doFinal(bytes, 12, bytes.size - 12) }) }
}

class KeystoreLinks(private val saved: SharedPreferences) : Links {
    override val install: String get() = saved.getString("install", null) ?: UUID.randomUUID().toString().also { saved.edit(commit = true) { putString("install", it) } }

    override fun load(): Link? = runCatching {
        val url = saved.getString("url", null) ?: return null
        Link(url, Sealed.open(saved.getString("token", null)!!), saved.getString("phone", "")!!, saved.getString("proof", null))
    }.getOrNull()

    override fun save(link: Link) {
        val token = Sealed.close(link.token)
        saved.edit(commit = true) { putString("url", link.url).putString("phone", link.phone).putString("proof", link.proof).putString("token", token) }
    }
    override fun forget() = saved.edit(commit = true) { remove("url").remove("phone").remove("token").remove("proof") }
}

/** One thing that must not lie about in the open, such as the key to the house. */
interface Secret {
    fun load(): String?
    fun save(text: String)
    fun forget()
}
class KeystoreSecret(private val saved: SharedPreferences, private val name: String) : Secret {
    override fun load(): String? = runCatching { saved.getString(name, null)?.let(Sealed::open) }.getOrNull()
    override fun save(text: String) { val sealed = Sealed.close(text); saved.edit(commit = true) { putString(name, sealed) } }
    override fun forget() = saved.edit(commit = true) { remove(name) }
}

/** A key pair for one pairing: the name it has on this phone, and the half the Mac gets. */
class ProofKey(val name: String, val public: String)

/** Signs with a key that Android only unlocks for a fingerprint, once for each use. */
interface Fingerprint {
    /** Null when the phone has no fingerprint set up. */
    fun newKey(): ProofKey?
    fun forgetAllBut(name: String?)
    /** Null when the owner cancelled. */
    suspend fun sign(key: String?, text: String, title: String): String?
}

/** Exactly what the service checks. */
fun proofText(digest: String, items: List<String>) = "pi-launcher:v1\n$digest\n${items.sorted().joinToString(",")}"

class PhoneFingerprint(private val activity: () -> Activity?) : Fingerprint {
    override fun newKey(): ProofKey? = runCatching {
        val name = PREFIX + UUID.randomUUID()
        val spec = KeyGenParameterSpec.Builder(name, KeyProperties.PURPOSE_SIGN).setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1")).setDigests(KeyProperties.DIGEST_SHA256)
            .setUserAuthenticationRequired(true).setUserAuthenticationParameters(0, KeyProperties.AUTH_BIOMETRIC_STRONG).setInvalidatedByBiometricEnrollment(true).build()
        val pair = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, STORE).apply { initialize(spec) }.generateKeyPair()
        ProofKey(name, Base64.encodeToString(pair.public.encoded, Base64.NO_WRAP))
    }.getOrNull()

    override fun forgetAllBut(name: String?) = KeyStore.getInstance(STORE).run { load(null); aliases().toList().filter { it.startsWith(PREFIX) && it != name }.forEach(::deleteEntry) }

    override suspend fun sign(key: String?, text: String, title: String): String? {
        val screen = activity() ?: return null
        val signature = runCatching {
            val secret = KeyStore.getInstance(STORE).apply { load(null) }.getKey(key, null) as PrivateKey
            Signature.getInstance("SHA256withECDSA").apply { initSign(secret) }
        }.getOrNull() ?: throw NoFingerprint()
        return suspendCancellableCoroutine { waiting ->
            val stop = CancellationSignal()
            waiting.invokeOnCancellation { stop.cancel() }
            val now = screen.mainExecutor
            BiometricPrompt.Builder(screen).setTitle(title).setAllowedAuthenticators(BIOMETRIC_STRONG).setConfirmationRequired(false)
                .setNegativeButton("Cancel", now) { _, _ -> if (waiting.isActive) waiting.resume(null) }.build()
                .authenticate(BiometricPrompt.CryptoObject(signature), stop, now, object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                        val signed = runCatching { result.cryptoObject!!.signature!!.run { update(text.toByteArray()); sign() } }.getOrNull()
                        if (waiting.isActive) waiting.resume(signed?.let { Base64.encodeToString(it, Base64.NO_WRAP) })
                    }
                    override fun onAuthenticationError(code: Int, message: CharSequence?) { if (waiting.isActive) waiting.resume(null) }
                })
        }
    }
    private companion object { const val STORE = "AndroidKeyStore"; const val PREFIX = "proof-" }
}

/** There is no key to sign with: no fingerprint when the phone was connected, or the fingerprints have changed since. */
class NoFingerprint : Exception()
