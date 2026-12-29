package app.termora.plugin.marketplace

import app.termora.Ed25519
import java.io.InputStream
import java.security.PublicKey
import java.util.Base64

/** Termora publishes unpadded base64url. Older catalogs can use standard Base64. */
internal object MarketplaceSignature {
    private val publisher = Ed25519.generatePublic(
        Base64.getDecoder().decode("MCowBQYDK2VwAyEAHPyJ5kt2UHWYUPnWU84DOEhCCUE5FEpzdAbeTCNV31A")
    )

    fun verify(archive: InputStream, encoded: String, key: PublicKey = publisher): Boolean {
        if (encoded.length != 86 && encoded.length != 88) return false
        val decoder = if ('-' in encoded || '_' in encoded) Base64.getUrlDecoder() else Base64.getDecoder()
        val signature = try {
            decoder.decode(encoded)
        } catch (_: IllegalArgumentException) {
            return false
        }
        return signature.size == 64 && Ed25519.verify(key, archive, signature)
    }
}
