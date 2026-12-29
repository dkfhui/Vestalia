package com.dkfhui.vestalia.signin

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.ProviderException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Keeps the Fireboard token between runs of the app. Calls may block. */
interface TokenStore {
    /** The saved token, or null if there is none that can be read. */
    fun load(): String?

    /** Replaces the saved token, or deletes it if [token] is null. Returns false if it couldn't. */
    fun save(token: String?): Boolean
}

private const val KEYSTORE = "AndroidKeyStore"
private const val KEY_ALIAS = "fireboard-token"
private const val PREFERENCE = "token"
private const val CIPHER = "AES/GCM/NoPadding"
private const val IV_BYTES = 12
private const val TAG_BITS = 128

/** Saves the token encrypted with a key that never leaves the phone's Android Keystore. */
class EncryptedTokenStore(context: Context) : TokenStore {
    private val preferences = context.getSharedPreferences("fireboard", Context.MODE_PRIVATE)

    override fun load(): String? {
        val saved = preferences.getString(PREFERENCE, null) ?: return null
        // Failing to decrypt means that the key is gone, say after moving to a new phone.
        // The user then signs in again.
        return try {
            val bytes = Base64.decode(saved, Base64.NO_WRAP)
            val cipher = Cipher.getInstance(CIPHER)
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(TAG_BITS, bytes, 0, IV_BYTES))
            cipher.doFinal(bytes, IV_BYTES, bytes.size - IV_BYTES).decodeToString()
        } catch (_: GeneralSecurityException) {
            null
        } catch (_: ProviderException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    override fun save(token: String?): Boolean {
        if (token == null) return preferences.edit().remove(PREFERENCE).commit()
        val bytes = try {
            val cipher = Cipher.getInstance(CIPHER)
            cipher.init(Cipher.ENCRYPT_MODE, key())
            cipher.iv + cipher.doFinal(token.encodeToByteArray())
        } catch (_: GeneralSecurityException) {
            return false
        } catch (_: ProviderException) {
            return false
        }
        return preferences.edit().putString(PREFERENCE, Base64.encodeToString(bytes, Base64.NO_WRAP)).commit()
    }

    private fun key(): SecretKey {
        val keyStore = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val purposes = KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE).run {
            init(
                KeyGenParameterSpec.Builder(KEY_ALIAS, purposes)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .build(),
            )
            generateKey()
        }
    }
}
