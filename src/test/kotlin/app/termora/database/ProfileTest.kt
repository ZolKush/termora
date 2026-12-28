package app.termora.database

import org.jetbrains.exposed.v1.crypt.Algorithms
import org.jetbrains.exposed.v1.jdbc.*
import org.jetbrains.exposed.v1.jdbc.transactions.TransactionManager
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import java.io.File
import java.nio.file.Files
import kotlin.test.*

class ProfileTest {
    private val root = Files.createTempDirectory("termora-profile").toFile()
    private val databases = mutableListOf<Database>()
    private val key = "1234567890abcdef"
    private val salt = "0123456789ab"
    private val phrase = "sample passphrase"
    private val original = root.resolve("source").apply { mkdir() }
    private val destination = root.resolve("destination").apply { mkdir() }

    @AfterTest fun cleanup() {
        databases.forEach { TransactionManager.closeAndUnregister(it) }
        root.deleteRecursively()
    }

    private fun connect(dir: File): Database {
        val file = dir.resolve("config/termora.db")
        file.parentFile.mkdirs()
        return Database.connect("jdbc:sqlite:" + file.absolutePath).also { databases.add(it) }
    }

    private fun legacy(): Database {
        val db = connect(original)
        transaction(db) {
            SchemaUtils.create(UnsafeSettingEntity)
            for ((k, v) in mapOf("__DB_PASSWORD" to key, "__DB_SALT" to salt)) {
                UnsafeSettingEntity.insert {
                    it[name] = k
                    it[value] = v
                }
            }
            val encrypted = Algorithms.AES_256_PBE_GCM(key, salt).encrypt("credential")
            exec("CREATE TABLE tb_setting (value TEXT)")
            exec("INSERT INTO tb_setting VALUES ('$encrypted')")
        }
        original.resolve("known_hosts").writeText("fixture")
        original.resolve("storage").mkdir()
        original.resolve("storage/legacy").writeText("v1")
        return db
    }

    private fun metadata(db: Database) = transaction(db) {
        UnsafeSettingEntity.selectAll().associate { it[UnsafeSettingEntity.name] to it[UnsafeSettingEntity.value] }
    }

    @Test fun cancelAndFailedProtectionKeepOldKey() {
        val db = legacy()
        val previous = metadata(db)
        assertFails { DatabaseSecret(db, { error("cancelled") }, { error("unexpected") }) }
        assertEquals(previous, metadata(db))
        assertFails { DatabaseSecret(db, {}, { error("locked") }) }
        assertEquals(previous, metadata(db))
        transaction(db) { UnsafeSettingEntity.deleteAll() }
        assertFails { DatabaseSecret(db, {}, { "unexpected" }) }
        assertTrue(metadata(db).isEmpty())
    }

    @Test fun migrateExportRestore() {
        val db = legacy()
        val backup = ProfileBackup(original, { _, _ -> phrase.toCharArray() }, { check(it == "old-vault"); key })
        val migrated = DatabaseSecret(db, { backup.beforeMigration() }, {
            check(original.listFiles()!!.any { it.extension == "termora" })
            assertEquals(key, it)
            "old-vault"
        })
        assertEquals(mapOf("__DB_VAULT" to "old-vault", "__DB_SALT" to salt), metadata(db))
        assertEquals(key, migrated.password)
        assertFails { DatabaseSecret(db, unlock = { error("unavailable") }) }
        assertEquals("old-vault", metadata(db)["__DB_VAULT"])

        val archive = root.resolve("transfer.termora")
        backup.export(archive)
        assertFalse(archive.readBytes().decodeToString().contains(key))
        assertFails { ProfileBackup(destination, { _, _ -> "bad".toCharArray() }).restore(archive) }
        assertTrue(destination.list()!!.isEmpty())

        val restore = ProfileBackup(destination, { _, _ -> phrase.toCharArray() }, protect = { clear, _ ->
            check(clear == key)
            "new-vault"
        })
        restore.restore(archive)
        assertFails { restore.restore(archive) }
        assertEquals("fixture", destination.resolve("known_hosts").readText())
        assertEquals("v1", destination.resolve("storage/legacy").readText())
        val copy = connect(destination)
        val unlocked = DatabaseSecret(copy, unlock = { check(it == "new-vault"); key })
        transaction(copy) {
            exec("SELECT value FROM tb_setting") {
                assertTrue(it.next())
                assertEquals("credential", Algorithms.AES_256_PBE_GCM(unlocked.password, unlocked.salt).decrypt(it.getString(1)))
            }
        }
        val recovery = root.resolve("recovery").apply { mkdir() }
        ProfileBackup(recovery, { _, _ -> phrase.toCharArray() }).restore(original.listFiles()!!.single { it.extension == "termora" })
        assertEquals(key, metadata(connect(recovery))["__DB_PASSWORD"])
    }

    @Test fun windowsAccountProtection() {
        if (!System.getProperty("os.name").startsWith("Windows")) return
        val envelope = ProfileVault.protect(key, phrase.toCharArray())
        assertTrue(envelope.startsWith("dpapi1:"))
        assertEquals(key, ProfileVault.open(envelope))
    }
}
