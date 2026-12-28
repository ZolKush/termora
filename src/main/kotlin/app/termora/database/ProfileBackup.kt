package app.termora.database

import app.termora.Application
import app.termora.I18n
import java.io.*
import java.nio.file.Files
import java.nio.file.StandardOpenOption.CREATE_NEW
import java.sql.DriverManager
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** Only run while holding the profile lock, before starting plugins and background services. */
internal class ProfileBackup(
    private val root: File,
    private val ask: (String, Boolean) -> CharArray = ProfileVault::prompt,
    private val unlock: (String) -> String = ProfileVault::open,
    private val protect: (String, CharArray) -> String = ProfileVault::protect,
) {
    companion object {
        val current by lazy { ProfileBackup(Application.getBaseDataDir()) }
        private const val LIMIT = 128 * 1024 * 1024
    }

    private var backedUp = false
    private val magic = "TERMORA-BACKUP-1\n".toByteArray()
    private val database get() = root.resolve("config/termora.db")

    private fun checkpoint(file: File) {
        DriverManager.getConnection("jdbc:sqlite:" + file.absolutePath).use { db ->
            db.createStatement().use { statement ->
                statement.executeQuery("PRAGMA wal_checkpoint(TRUNCATE)").use { check(it.next() && it.getInt(1) == 0) }
                statement.executeQuery("PRAGMA quick_check").use { check(it.next() && it.getString(1) == "ok") }
            }
        }
    }

    fun beforeMigration(password: String? = null) {
        if (backedUp) return
        val target = root.resolve("before-upgrade-" + System.currentTimeMillis() + ".termora")
        val pass = ask(I18n.getString("termora.vault.backup", target.absolutePath), true)
        try {
            save(target, pass, password)
            backedUp = true
        } finally { pass.fill(' ') }
    }

    fun export(target: File) {
        check(database.isFile)
        val secret = DriverManager.getConnection("jdbc:sqlite:" + database.absolutePath).use { db ->
            db.createStatement().use { stmt ->
                stmt.executeQuery("SELECT value FROM tb_unsafe_setting WHERE name='__DB_VAULT'").use {
                    if (it.next()) unlock(it.getString(1)) else null
                }
            }
        }
        val pass = ask(I18n.getString("termora.vault.backup", target.absolutePath), true)
        try { save(target, pass, secret) } finally { pass.fill(' ') }
    }

    private fun save(target: File, pass: CharArray, password: String?) {
        check(!Files.isSymbolicLink(root.resolve("config").toPath()))
        check(!Files.isSymbolicLink(database.toPath()))
        if (database.exists()) checkpoint(database)
        val out = ByteArrayOutputStream()
        var size = 0L
        var entries = 0
        ZipOutputStream(out).use { zip ->
            fun include(file: File) {
                check(!Files.isSymbolicLink(file.toPath()))
                if (!file.isFile) return
                require(++entries <= 9999)
                size += file.length()
                require(size <= LIMIT - 1024)
                zip.putNextEntry(ZipEntry(file.relativeTo(root).invariantSeparatorsPath))
                file.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
            include(database)
            include(root.resolve("known_hosts"))
            root.resolve("storage").walkTopDown()
                .onFail { _, error -> throw error }
                .onEnter {
                    check(!Files.isSymbolicLink(it.toPath()))
                    true
                }
                .forEach { include(it) }
            if (password != null) {
                zip.putNextEntry(ZipEntry("unlock"))
                zip.write(password.toByteArray())
                zip.closeEntry()
            }
        }
        val data = out.toByteArray()
        val sealed = ProfileVault.seal(pass, data)
        require(magic.size + sealed.size <= LIMIT)
        Files.write(target.toPath(), magic + sealed, CREATE_NEW)
        val verified = read(target, pass)
        try { check(data.contentEquals(verified)) } finally { data.fill(0); verified.fill(0) }
    }

    private fun read(file: File, pass: CharArray): ByteArray {
        require(file.length() in (magic.size + 44).toLong()..LIMIT.toLong())
        val data = file.readBytes()
        require(data.copyOfRange(0, magic.size).contentEquals(magic))
        return ProfileVault.unseal(pass, data.copyOfRange(magic.size, data.size))
    }

    fun restore(file: File) {
        check(listOf("config", "storage", "known_hosts").none { root.resolve(it).exists() }) {
            "Restore requires an empty profile"
        }
        val pass = ask(I18n.getString("termora.vault.unlock"), false)
        val dir = Files.createTempDirectory(root.toPath(), "restore-")
        try {
            val contents = read(file, pass)
            var remaining = LIMIT
            var count = 0
            var secret: String? = null
            ZipInputStream(contents.inputStream()).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    require(++count <= 10000)
                    val name = entry.name
                    require(name.split('/').all { it.isNotBlank() && it != "." && it != ".." &&
                        ':' !in it && '\\' !in it && !it.endsWith('.') && !it.endsWith(' ') })
                    val bytes = zip.readNBytes(remaining + 1)
                    remaining -= bytes.size
                    require(remaining >= 0)
                    if (name == "unlock") {
                        require(secret == null && bytes.size in 1..1024)
                        secret = bytes.decodeToString(throwOnInvalidSequence = true)
                    } else {
                        require(name == "config/termora.db" || name == "known_hosts" || name.startsWith("storage/"))
                        val path = dir.resolve(name).normalize()
                        require(path.startsWith(dir))
                        Files.createDirectories(path.parent)
                        Files.write(path, bytes, CREATE_NEW)
                    }
                    bytes.fill(0)
                }
            }
            contents.fill(0)
            val snapshot = dir.resolve("config/termora.db").toFile()
            check(snapshot.exists() || Files.exists(dir.resolve("storage")))
            if (snapshot.exists()) checkpoint(snapshot)
            secret?.let { clear ->
                check(snapshot.isFile)
                val wrapped = protect(clear, pass)
                DriverManager.getConnection("jdbc:sqlite:" + snapshot.absolutePath).use { db ->
                    db.prepareStatement("UPDATE tb_unsafe_setting SET value=? WHERE name='__DB_VAULT'").use {
                        it.setString(1, wrapped)
                        check(it.executeUpdate() == 1)
                    }
                }
            }
            val moved = mutableListOf<File>()
            try {
                for (folder in dir.toFile().listFiles().orEmpty()) {
                    val dest = root.resolve(folder.name)
                    Files.move(folder.toPath(), dest.toPath())
                    moved.add(dest)
                }
            } catch (e: Exception) {
                for (item in moved.asReversed()) Files.move(item.toPath(), dir.resolve(item.name))
                throw e
            }
        } finally {
            pass.fill(' ')
            dir.toFile().deleteRecursively()
        }
    }
}
