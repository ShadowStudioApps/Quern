package com.quern.app.data.local

import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class PinHasherTest {

    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it.toInt() and 0xFF) }

    @Test
    fun deriveKeyMatchesRfc7914Section11Vectors() {
        // RFC 7914 Section 11 test vector 1: P="passwd", S="salt", c=1, dkLen=64
        val v1 = PinHasher.deriveKey(
            password = "passwd".toByteArray(Charsets.UTF_8),
            salt = "salt".toByteArray(Charsets.UTF_8),
            iterations = 1,
            keyBytes = 64
        )
        assertEquals(
            "55ac046e56e3089fec1691c22544b605f94185216dde0465e68b9d57c20dacbc49ca9cccf179b645991664b39d77ef317c71b845b1e30bd509112041d3a19783",
            v1.toHex()
        )

        // RFC 7914 Section 11 test vector 2: P="Password", S="NaCl", c=80000, dkLen=64
        val v2 = PinHasher.deriveKey(
            password = "Password".toByteArray(Charsets.UTF_8),
            salt = "NaCl".toByteArray(Charsets.UTF_8),
            iterations = 80_000,
            keyBytes = 64
        )
        assertEquals(
            "4ddcd8f60b98be21830cee5ef22701f9641a4418d04c0414aeff08876b34ab56a1d425a1225833549adb841b51c9b3176a272bdebba1d078478f62b397f33c8d",
            v2.toHex()
        )
    }

    @Test
    fun deriveKeyIsByteIdenticalToJvmSecretKeyFactory() {
        val salt = byteArrayOf(
            0x01, 0x23, 0x45, 0x67, 0x89.toByte(), 0xab.toByte(), 0xcd.toByte(), 0xef.toByte(),
            0x10, 0x32, 0x54, 0x76, 0x98.toByte(), 0xba.toByte(), 0xdc.toByte(), 0xfe.toByte()
        )
        val pin = "1234"
        val iterations = 100_000

        val expected = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            .generateSecret(PBEKeySpec(pin.toCharArray(), salt, iterations, 256))
            .encoded
        val actual = PinHasher.deriveKey(
            password = pin.toByteArray(Charsets.UTF_8),
            salt = salt,
            iterations = iterations,
            keyBytes = 32
        )

        assertArrayEquals(expected, actual)
    }
}
