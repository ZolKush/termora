package app.termora

import app.termora.plugin.marketplace.MarketplaceSignature
import java.security.KeyPairGenerator
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MarketplaceSignatureTest {
    @Test
    fun signedArchivesAcceptBothCatalogEncodings() {
        val keys = KeyPairGenerator.getInstance("Ed25519").generateKeyPair()
        val archive = "test archive".toByteArray()
        val signature = Ed25519.sign(keys.private, archive)
        for (encoder in listOf(Base64.getUrlEncoder().withoutPadding(), Base64.getEncoder())) {
            val encoded = encoder.encodeToString(signature)
            assertTrue(MarketplaceSignature.verify(archive.inputStream(), encoded, keys.public))
            assertFalse(MarketplaceSignature.verify((archive + 1.toByte()).inputStream(), encoded, keys.public))
            assertFalse(MarketplaceSignature.verify(archive.inputStream(), encoded))
        }
        assertFalse(MarketplaceSignature.verify(archive.inputStream(), ""))
        assertFalse(MarketplaceSignature.verify(archive.inputStream(), "!".repeat(86)))
    }
}
