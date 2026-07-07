package moe.ryoha.audixa.data

import java.io.EOFException
import java.io.InputStream
import java.io.OutputStream
import java.security.SecureRandom
import java.util.UUID
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

object EncryptedDriveBlobCodec {
    const val KEY_SIZE_BYTES = 32
    const val NONCE_SIZE_BYTES = 12
    const val TAG_SIZE_BYTES = 16
    const val MAX_CHUNK_PLAINTEXT_BYTES = 1024 * 1024
    const val OBJECT_FILE_EXTENSION = ".adb"

    private val magic = "AUDIXA-DBLOB-V1\n".toByteArray(Charsets.US_ASCII)
    private val secureRandom = SecureRandom()

    fun createOpaqueObjectName(): String =
        "audixa-object-${UUID.randomUUID().toString().replace("-", "")}$OBJECT_FILE_EXTENSION"

    fun isOpaqueObjectName(name: String?): Boolean =
        name != null && name.startsWith("audixa-object-") && name.endsWith(OBJECT_FILE_EXTENSION)

    fun createKey(): ByteArray =
        ByteArray(KEY_SIZE_BYTES).also { secureRandom.nextBytes(it) }

    fun validateKey(key: ByteArray) {
        require(key.size == KEY_SIZE_BYTES) {
            "Audixa Drive key must be exactly $KEY_SIZE_BYTES bytes."
        }
    }

    fun encrypt(input: InputStream, output: OutputStream, key: ByteArray) {
        validateKey(key)
        output.write(magic)
        val buffer = ByteArray(MAX_CHUNK_PLAINTEXT_BYTES)
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            if (read == 0) continue

            val nonce = ByteArray(NONCE_SIZE_BYTES).also { secureRandom.nextBytes(it) }
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_SIZE_BYTES * 8, nonce))
            val encryptedChunk = cipher.doFinal(buffer, 0, read)

            output.writeUInt32(read)
            output.write(nonce)
            output.write(encryptedChunk)
        }
    }

    fun decrypt(input: InputStream, output: OutputStream, key: ByteArray) {
        validateKey(key)
        val header = ByteArray(magic.size)
        input.readExactly(header, "encrypted blob header")
        if (!header.contentEquals(magic)) {
            error("Input is not an Audixa encrypted Drive blob.")
        }

        while (true) {
            val lengthBytes = ByteArray(4)
            val lengthRead = input.readUpTo(lengthBytes)
            if (lengthRead == 0) break
            if (lengthRead != lengthBytes.size) {
                throw EOFException("Encrypted Drive blob ended inside a chunk length field.")
            }

            val plaintextLength = lengthBytes.readUInt32()
            if (plaintextLength > MAX_CHUNK_PLAINTEXT_BYTES) {
                error("Encrypted blob chunk is too large: $plaintextLength bytes.")
            }

            val nonce = ByteArray(NONCE_SIZE_BYTES)
            input.readExactly(nonce, "encrypted blob nonce")
            val encryptedChunk = ByteArray(plaintextLength + TAG_SIZE_BYTES)
            input.readExactly(encryptedChunk, "encrypted blob chunk")

            try {
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_SIZE_BYTES * 8, nonce))
                output.write(cipher.doFinal(encryptedChunk))
            } catch (error: AEADBadTagException) {
                throw java.io.IOException("Encrypted Drive blob authentication failed.", error)
            }
        }
    }

    fun hasMagic(input: InputStream): Boolean {
        val header = ByteArray(magic.size)
        return input.readUpTo(header) == magic.size && header.contentEquals(magic)
    }

    private fun OutputStream.writeUInt32(value: Int) {
        write(byteArrayOf(
            ((value ushr 24) and 0xff).toByte(),
            ((value ushr 16) and 0xff).toByte(),
            ((value ushr 8) and 0xff).toByte(),
            (value and 0xff).toByte()
        ))
    }

    private fun ByteArray.readUInt32(): Int =
        ((this[0].toInt() and 0xff) shl 24) or
            ((this[1].toInt() and 0xff) shl 16) or
            ((this[2].toInt() and 0xff) shl 8) or
            (this[3].toInt() and 0xff)

    private fun InputStream.readExactly(target: ByteArray, label: String) {
        val read = readUpTo(target)
        if (read != target.size) {
            throw EOFException("Encrypted Drive blob ended while reading $label.")
        }
    }

    private fun InputStream.readUpTo(target: ByteArray): Int {
        var total = 0
        while (total < target.size) {
            val read = read(target, total, target.size - total)
            if (read < 0) break
            total += read
        }
        return total
    }
}
