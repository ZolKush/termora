package app.termora

import app.termora.database.ProfileVault
import app.termora.plugin.PluginFiles
import app.termora.transfer.internal.sftp.shellArgument
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.*

class SecurityTest {
    @Test fun encryptedBackup() {
        val secret = "demo-passphrase".toCharArray()
        val bytes = "sample".toByteArray()
        val backup = ProfileVault.seal(secret, bytes)
        assertContentEquals(bytes, ProfileVault.unseal(secret, backup))
        assertFails { ProfileVault.unseal("wrong".toCharArray(), backup) }
        backup[backup.lastIndex] = backup.last().inc()
        assertFails { ProfileVault.unseal(secret, backup) }
    }

    @Test fun xmlPolicy() {
        for (xml in listOf("<!DOCTYPE plugin><plugin/>", "<!DOCTYPE plugin SYSTEM 'urn:test'><plugin/>")) {
            assertFails { SafeXml.builder().parse(xml.byteInputStream()) }
            assertFails { SafeXml.reader().read(xml.reader()) }
        }
        assertEquals("plugin", SafeXml.builder().parse("<plugin/>".byteInputStream()).documentElement.tagName)
    }

    @Test fun pluginEntries() {
        val root = Files.createTempDirectory("termora-test").toFile()
        try {
            for (name in listOf("../outside", "/absolute", "C:/file", "dir\\file", "CON", "a:stream", "library.jar")) {
                val archive = root.resolve("input.zip")
                ZipOutputStream(archive.outputStream()).use {
                    it.putNextEntry(ZipEntry(name))
                    it.write(1)
                }
                val dest = Files.createTempDirectory(root.toPath(), "stage").toFile()
                if (name == "library.jar") {
                    PluginFiles.extract(archive, dest)
                    assertTrue(dest.resolve(name).isFile)
                } else assertFails { PluginFiles.extract(archive, dest) }
            }
            assertFalse(root.resolve("outside").exists())
            assertFalse(PluginFiles.validId(".."))
            assertFalse(PluginFiles.validId("sync"))
            assertTrue(PluginFiles.validId("migration"))
        } finally { root.deleteRecursively() }
    }

    @Test fun quotedArguments() {
        assertEquals("'file with spaces'", shellArgument("file with spaces"))
        assertEquals("'a'\\''b'", shellArgument("a'b"))
        assertFails { shellArgument("\u0000") }
    }
}
