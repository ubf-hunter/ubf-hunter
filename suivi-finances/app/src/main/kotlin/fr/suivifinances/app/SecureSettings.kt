package fr.suivifinances.app

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class SyncConfig(val repo: String, val path: String, val token: String)

/** Réglages de la synchro. Le jeton est chiffré (AES-GCM) avec une clé qui ne quitte jamais l'Android Keystore. */
class SecureSettings(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("reglages_synchro", Context.MODE_PRIVATE)

    fun repo(): String = prefs.getString(KEY_REPO, "").orEmpty()
    fun path(): String = prefs.getString(KEY_PATH, "finances.json").orEmpty()
    fun hasToken(): Boolean = token() != null
    fun isConfigured(): Boolean = load() != null

    /** [token] `null` ou vide : on garde le jeton déjà enregistré. */
    fun save(repo: String, path: String, token: String?) {
        val editor = prefs.edit().putString(KEY_REPO, repo.trim()).putString(KEY_PATH, path.trim())
        if (!token.isNullOrBlank()) editor.putString(KEY_TOKEN, encrypt(token.trim()))
        editor.apply()
    }

    fun load(): SyncConfig? {
        val token = token() ?: return null
        val repo = repo()
        val path = path()
        if (repo.isBlank() || path.isBlank()) return null
        return SyncConfig(repo, path, token)
    }

    /** Réservé aux appels réseau : ne jamais l'afficher ni le journaliser. */
    fun token(): String? = prefs.getString(KEY_TOKEN, null)?.let { decrypt(it) }

    private fun key(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return generator.generateKey()
    }

    private fun encrypt(plain: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val encrypted = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(cipher.iv, Base64.NO_WRAP) + ":" + Base64.encodeToString(encrypted, Base64.NO_WRAP)
    }

    private fun decrypt(stored: String): String? = try {
        val (iv, data) = stored.split(":", limit = 2)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, Base64.decode(iv, Base64.NO_WRAP)))
        String(cipher.doFinal(Base64.decode(data, Base64.NO_WRAP)), Charsets.UTF_8)
    } catch (e: Exception) {
        null // clé perdue ou valeur abîmée : on demandera de ressaisir le jeton
    }

    private companion object {
        const val KEY_REPO = "depot"
        const val KEY_PATH = "fichier"
        const val KEY_TOKEN = "jeton_chiffre"
        const val KEY_ALIAS = "suivi_finances_jeton"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
    }
}
