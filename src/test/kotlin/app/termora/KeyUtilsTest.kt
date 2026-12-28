package app.termora

import org.apache.sshd.common.config.keys.KeyUtils
import org.apache.sshd.common.config.keys.writer.openssh.OpenSSHKeyPairResourceWriter
import org.apache.sshd.common.keyprovider.KeyPairProvider
import java.io.ByteArrayOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class KeyUtilsTest {
    @Test
    fun test() {
        assertEquals(KeyUtils.getKeySize(KeyUtils.generateKeyPair("ssh-rsa", 1024).private), 1024)
        assertEquals(KeyUtils.getKeySize(KeyUtils.generateKeyPair("ssh-rsa", 1024).public), 1024)
    }


    @Test
    fun test_ECDSA() {
        assertEquals(KeyUtils.getKeySize(KeyUtils.generateKeyPair(KeyPairProvider.ECDSA_SHA2_NISTP256, 256).private), 256)
        assertEquals(KeyUtils.getKeySize(KeyUtils.generateKeyPair(KeyPairProvider.ECDSA_SHA2_NISTP256, 256).public), 256)

        assertEquals(KeyUtils.getKeySize(KeyUtils.generateKeyPair(KeyPairProvider.ECDSA_SHA2_NISTP384, 384).private), 384)
        assertEquals(KeyUtils.getKeySize(KeyUtils.generateKeyPair(KeyPairProvider.ECDSA_SHA2_NISTP384, 384).public), 384)

        assertEquals(KeyUtils.getKeySize(KeyUtils.generateKeyPair(KeyPairProvider.ECDSA_SHA2_NISTP521, 521).private), 521)
        assertEquals(KeyUtils.getKeySize(KeyUtils.generateKeyPair(KeyPairProvider.ECDSA_SHA2_NISTP521, 521).public), 521)
    }

    @Test
    fun test_ed25519() {
        val keyPair = KeyUtils.generateKeyPair(KeyPairProvider.SSH_ED25519, 256)
        assertEquals(KeyUtils.getKeyType(keyPair), KeyPairProvider.SSH_ED25519)
        // MINA reports -1 for some provider-specific key types. Verify the actual key material and storage round trip.
        val encoded = java.util.Base64.getEncoder()
        val saved = app.termora.keymgr.OhKeyPair.empty.copy(type = "ED25519",
            publicKey = encoded.encodeToString(keyPair.public.encoded),
            privateKey = encoded.encodeToString(keyPair.private.encoded))
        val restored = app.termora.keymgr.OhKeyPairKeyPairProvider.generateKeyPair(saved)
        assertEquals(32, org.bouncycastle.asn1.x509.SubjectPublicKeyInfo.getInstance(restored.public.encoded).publicKeyData.bytes.size)
        val signature = java.security.Signature.getInstance("Ed25519", org.bouncycastle.jce.provider.BouncyCastleProvider())
        val data = "termora-test".toByteArray()
        signature.initSign(restored.private)
        signature.update(data)
        val signed = signature.sign()
        signature.initVerify(keyPair.public)
        signature.update(data)
        assertTrue(signature.verify(signed))

        val baos = ByteArrayOutputStream()

        OpenSSHKeyPairResourceWriter.INSTANCE
            .writePublicKey(keyPair.public, null, baos)

        assertTrue(baos.toString().startsWith(KeyPairProvider.SSH_ED25519))

        baos.reset()

        OpenSSHKeyPairResourceWriter.INSTANCE
            .writePrivateKey(keyPair, null, null, baos)

        assertTrue(baos.toString().startsWith("-----BEGIN OPENSSH PRIVATE KEY-----"))


    }
}
