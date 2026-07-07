package moe.ryoha.audixa

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import moe.ryoha.audixa.data.EncryptedDriveBlobCodec
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EncryptedDriveBlobCodecTest {
    @Test
    fun roundTripsChunkedData() {
        val key = EncryptedDriveBlobCodec.createKey()
        val plaintext = ByteArray(EncryptedDriveBlobCodec.MAX_CHUNK_PLAINTEXT_BYTES + 12345) {
            (it % 251).toByte()
        }
        val encrypted = ByteArrayOutputStream()

        EncryptedDriveBlobCodec.encrypt(ByteArrayInputStream(plaintext), encrypted, key)

        assertTrue(encrypted.size() > plaintext.size)
        assertTrue(EncryptedDriveBlobCodec.hasMagic(ByteArrayInputStream(encrypted.toByteArray())))

        val decrypted = ByteArrayOutputStream()
        EncryptedDriveBlobCodec.decrypt(ByteArrayInputStream(encrypted.toByteArray()), decrypted, key)
        assertArrayEquals(plaintext, decrypted.toByteArray())
    }

    @Test(expected = IOException::class)
    fun rejectsTamperedData() {
        val key = EncryptedDriveBlobCodec.createKey()
        val encrypted = ByteArrayOutputStream()
        EncryptedDriveBlobCodec.encrypt(ByteArrayInputStream(byteArrayOf(1, 2, 3, 4, 5)), encrypted, key)
        val bytes = encrypted.toByteArray()
        bytes[bytes.lastIndex] = (bytes.last().toInt() xor 0x80).toByte()

        EncryptedDriveBlobCodec.decrypt(ByteArrayInputStream(bytes), ByteArrayOutputStream(), key)
    }
}
