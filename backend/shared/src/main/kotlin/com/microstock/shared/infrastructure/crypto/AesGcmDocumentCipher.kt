// AES-256-GCM implementation of DocumentCipher. Module: shared (module 0). Rules: IDN-04.

package com.microstock.shared.infrastructure.crypto

import com.microstock.shared.SharedProperties
import com.microstock.shared.api.crypto.DocumentCipher
import com.microstock.shared.api.crypto.EncryptedDocument
import org.springframework.stereotype.Component
import java.security.GeneralSecurityException
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Encrypts with AES-256-GCM using the key in `microstock.documents.encryption-key` (base64, 32 bytes).
 * The app refuses to start without a valid key, so documents can never be stored unencrypted.
 * In AWS the key comes from a secret store; moving to KMS envelope encryption only changes this class.
 */
@Component
class AesGcmDocumentCipher(
    properties: SharedProperties,
) : DocumentCipher {
    private val key: SecretKeySpec
    private val keyVersion = properties.documents.keyVersion
    private val random = SecureRandom()

    init {
        val raw =
            runCatching { Base64.getDecoder().decode(properties.documents.encryptionKey) }
                .getOrDefault(ByteArray(0))
        require(raw.size == KEY_BYTES) {
            "microstock.documents.encryption-key must be $KEY_BYTES bytes, base64-encoded " +
                "(set MICROSTOCK_DOCUMENTS_ENCRYPTION_KEY; generate one with `openssl rand -base64 32`)"
        }
        key = SecretKeySpec(raw, "AES")
    }

    override fun encrypt(plain: ByteArray): EncryptedDocument {
        val iv = ByteArray(IV_BYTES).also(random::nextBytes)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(TAG_BITS, iv))
        return EncryptedDocument(cipher.doFinal(plain), iv, keyVersion)
    }

    override fun decrypt(document: EncryptedDocument): ByteArray {
        check(document.keyVersion == keyVersion) { "Document was encrypted with key '${document.keyVersion}'" }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, document.iv))
        return try {
            cipher.doFinal(document.ciphertext)
        } catch (e: GeneralSecurityException) {
            throw IllegalStateException("Document could not be decrypted: it was changed or the key is wrong", e)
        }
    }

    private companion object {
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val KEY_BYTES = 32
        const val IV_BYTES = 12
        const val TAG_BITS = 128
    }
}
