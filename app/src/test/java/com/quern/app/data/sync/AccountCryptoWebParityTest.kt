package com.quern.app.data.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Cross-platform crypto parity test verifying that Android's [AccountCrypto] matches
 * the website's WebCrypto implementation (`web/js/crypto.js` & `web/tests/parity.test.mjs`)
 * byte-for-byte on identical inputs.
 */
class AccountCryptoWebParityTest {

    @Test
    fun deriveAndDecryptMatchWebCryptoVectorsByteForByte() {
        val email = "  Test.User@Example.COM "
        val password = "correct-horse-battery-staple"
        val expectedAuthSecret = "p4aIh_uAvziS32TpcNF_8Ge2PZxLVlTsJnataB_yyi8"
        val expectedEncKeyB64 = "QjSjSsypQooBMD1g5gszAjeEKz947Cd1nKkd39F9XW4"
        val expectedSampleJson =
            """{"formatVersion":1,"addons":[{"manifestUrl":"https://example.com/manifest.json","name":"Example Addon","enabled":true,"order":0}],"hiddenCatalogKeys":["com.example.addon_movie_top"],"homeRowOrder":["com.example.addon_movie_top","tmdb_trending_movies","server_srv1_latest"]}"""
        val webSealedPayload =
            "v1.AQIDBAUGBwgJCgsM.2SeNacb4tlaBqGXODsxcerFUBCPcxjSe2jhpwLeSXaH5ISNEkq9zypZ6KrAbI5dpAfDZryXBaR2B_72IqwhrNAmHhfwfTEiJzewcFVCBdw-QpJKnpWSQFvHJwyjeDhOd3wJq3jbdf9okp9R6gMpMUWvrZkRF4lggrjbPvoAifZLw9CrZHLT5jL_nvrxsRpeGNb4wCw9v7MnATfwVOsaIK5iQvE1bJMnII8WPVw29Tb34OgEXmk9ZCrNiZuL8Y8pcUTayqoDunfw6fjpupV-h1DX0aR7HieasrYRJFqMYxKObf5AeoCLNBP-XNouNYoUeXACA99svISMErzRExtw7eNzi6KiEZ_iqRn50dJpAZixZAw4xBx2fFbqDIQs4ERaXpQ"

        val keys = AccountCrypto.derive(email, password)
        assertEquals(expectedAuthSecret, keys.authSecret)
        assertEquals(expectedEncKeyB64, AccountCrypto.b64url(keys.encKey))

        // Decrypt the exact ciphertext produced by web/js/crypto.js
        val decryptedFromWeb = AccountCrypto.decrypt(webSealedPayload, keys.encKey)
        assertEquals(expectedSampleJson, decryptedFromWeb)

        // Encrypt on Android and verify round-trip + wrong-key rejection
        val androidSealed = AccountCrypto.encrypt(expectedSampleJson, keys.encKey)
        assertNotNull(AccountCrypto.decrypt(androidSealed, keys.encKey))
        assertEquals(expectedSampleJson, AccountCrypto.decrypt(androidSealed, keys.encKey))
        assertNull(AccountCrypto.decrypt(webSealedPayload, ByteArray(32) { 9 }))
    }
}
