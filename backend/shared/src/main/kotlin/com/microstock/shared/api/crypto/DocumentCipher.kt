// Encrypts uploaded documents (stockist IDs, brand licences) before they are stored.
// Module: shared (module 0). Rules: IDN-04 (stockist documents are encrypted at rest).

package com.microstock.shared.api.crypto

/**
 * Encrypts and decrypts document bytes with an authenticated cipher.
 *
 * IDN-04: documents are never written to storage in plain form. Modules call [encrypt] before
 * saving and [decrypt] only when an authorised person views the document (and audit that view).
 */
interface DocumentCipher {
    /**
     * Encrypts [plain].
     *
     * @return the ciphertext with everything needed to decrypt it (except the key)
     */
    fun encrypt(plain: ByteArray): EncryptedDocument

    /**
     * Decrypts a document produced by [encrypt].
     *
     * @throws IllegalStateException if the data was changed or was encrypted with another key
     */
    fun decrypt(document: EncryptedDocument): ByteArray
}

/**
 * Encrypted bytes as stored in a module's table.
 *
 * @property ciphertext the encrypted bytes, including the authentication tag
 * @property iv the random nonce used for this document (never reused)
 * @property keyVersion which key encrypted it, so keys can be rotated later
 */
class EncryptedDocument(
    val ciphertext: ByteArray,
    val iv: ByteArray,
    val keyVersion: String,
)
