package app.termora.database

import app.termora.AES
import app.termora.I18n
import com.sun.jna.platform.win32.Crypt32Util
import org.bouncycastle.crypto.generators.Argon2BytesGenerator
import org.bouncycastle.crypto.params.Argon2Parameters
import java.io.File
import java.security.SecureRandom
import java.util.Base64
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.swing.*

/** Versioned envelopes. Never create a new password if an existing vault cannot be opened. */
internal object ProfileVault {
    private val random = SecureRandom()
    private val secretTool = File("/usr/bin/secret-tool")
    private val windows = System.getProperty("os.name").startsWith("Windows")
    private fun encode(data: ByteArray) = Base64.getEncoder().encodeToString(data)
    private fun decode(value: String) = Base64.getDecoder().decode(value)
    fun randomHex(size: Int) = java.util.HexFormat.of().formatHex(random.generateSeed(size))

    fun prompt(message: String, confirm: Boolean): CharArray {
        val first = JPasswordField(30)
        val second = JPasswordField(30)
        val fields = mutableListOf<Any>(message, first)
        if (confirm) fields.addAll(listOf(I18n.getString("termora.vault.repeat"), second))
        try {
            while (true) {
                val result = JOptionPane.showConfirmDialog(null, fields.toTypedArray(), "Termora",
                    JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE)
                check(result == JOptionPane.OK_OPTION) { "Unlock cancelled" }
                val value = first.password
                if (!confirm) return value
                val repeat = second.password
                val valid = value.size >= 12 && value.contentEquals(repeat)
                repeat.fill(' ')
                if (valid) return value
                value.fill(' ')
                JOptionPane.showMessageDialog(null, I18n.getString("termora.vault.mismatch"))
            }
        } finally {
            first.text = ""
            second.text = ""
        }
    }

    private fun derive(passphrase: CharArray, salt: ByteArray): ByteArray {
        val params = Argon2Parameters.Builder(Argon2Parameters.ARGON2_id)
            .withSalt(salt).withMemoryAsKB(65536).withIterations(3).withParallelism(1).build()
        return ByteArray(32).also { key ->
            Argon2BytesGenerator().apply { init(params) }.generateBytes(passphrase, key)
        }
    }

    fun seal(passphrase: CharArray, data: ByteArray): ByteArray {
        val salt = random.generateSeed(16)
        val iv = random.generateSeed(12)
        val key = derive(passphrase, salt)
        return try { salt + iv + AES.GCM.encrypt(key, iv, data) } finally { key.fill(0) }
    }

    fun unseal(passphrase: CharArray, bytes: ByteArray): ByteArray {
        require(bytes.size >= 44)
        val key = derive(passphrase, bytes.copyOfRange(0, 16))
        return try {
            AES.GCM.decrypt(key, bytes.copyOfRange(16, 28), bytes.copyOfRange(28, bytes.size))
        } finally { key.fill(0) }
    }

    private fun service(id: String, secret: String? = null): String {
        UUID.fromString(id)
        val args = if (secret == null) listOf("lookup") else listOf("store", "--label=Termora")
        val proc = ProcessBuilder(listOf(secretTool.path) + args + listOf("application", "termora", "profile", id))
            .redirectError(ProcessBuilder.Redirect.DISCARD).start()
        try {
            proc.outputStream.use { if (secret != null) it.write(secret.toByteArray()) }
            check(proc.waitFor(45, TimeUnit.SECONDS) && proc.exitValue() == 0) { "Secret Service is locked or unavailable" }
            return proc.inputStream.bufferedReader().use { it.readText().trimEnd() }
        } finally {
            if (proc.isAlive) proc.destroyForcibly()
        }
    }

    fun protect(secret: String, fallback: CharArray? = null): String {
        val bytes = secret.toByteArray()
        try {
            val system = runCatching {
                val result = if (windows) {
                    "dpapi1:" + encode(Crypt32Util.cryptProtectData(bytes))
                } else {
                    check(secretTool.canExecute())
                    val id = UUID.randomUUID().toString()
                    service(id, secret)
                    "service1:$id"
                }
                check(open(result) == secret)
                result
            }.getOrNull()
            if (system != null) return system
            val pass = fallback ?: prompt(I18n.getString("termora.vault.create"), true)
            return try {
                val encrypted = seal(pass, bytes)
                check(unseal(pass, encrypted).contentEquals(bytes))
                "argon1:" + encode(encrypted)
            } finally { if (fallback == null) pass.fill(' ') }
        } finally { bytes.fill(0) }
    }

    fun open(value: String): String {
        val body = value.substringAfter(':')
        return when (value.substringBefore(':')) {
            "dpapi1" -> Crypt32Util.cryptUnprotectData(decode(body)).decodeToString()
            "service1" -> service(body)
            "argon1" -> {
                val pass = prompt(I18n.getString("termora.vault.unlock"), false)
                try { unseal(pass, decode(body)).decodeToString() } finally { pass.fill(' ') }
            }
            else -> error("Unsupported vault version")
        }.also { require(it.isNotBlank()) }
    }
}
