package app.termora.plugin

import app.termora.Application
import java.io.File
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.StandardOpenOption.CREATE_NEW
import java.util.jar.JarFile
import java.util.zip.ZipInputStream
import java.util.prefs.Preferences
import javax.swing.JOptionPane
import javax.swing.SwingUtilities
import org.apache.commons.codec.digest.DigestUtils

internal object PluginFiles {
    const val MAX_BYTES = 256L * 1024 * 1024
    private val idPattern = Regex("[A-Za-z0-9][A-Za-z0-9._-]{0,99}")
    private val reserved = Regex("(?i)(con|prn|aux|nul|com[0-9]|lpt[0-9])([.].*)?")

    fun validId(id: String) = !id.equals("sync", ignoreCase = true) && idPattern.matches(id) && !id.endsWith('.') && !reserved.matches(id)

    fun bounded(stream: InputStream, limit: Int = 1024 * 1024): ByteArray =
        stream.use { it.readNBytes(limit + 1).also { bytes -> require(bytes.size <= limit) } }

    // Extract into an empty, private directory. Never materialize links or overwrite existing files.
    fun extract(archive: File, folder: File) {
        require(archive.length() <= MAX_BYTES && folder.list()?.isEmpty() == true)
        val root = folder.toPath().toRealPath()
        var budget = MAX_BYTES
        var entries = 0
        val buffer = ByteArray(32768)
        ZipInputStream(archive.inputStream().buffered()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                require(++entries <= 2048)
                val name = entry.name.removeSuffix("/")
                require(name.length in 1..512 && name.split('/').all {
                    it.isNotBlank() && !it.endsWith('.') && !it.endsWith(' ') &&
                        !reserved.matches(it) && it.none { c -> c == '\\' || c == ':' || c.isISOControl() }
                })
                val path = root.resolve(name).normalize()
                require(path.startsWith(root) && path != root)
                if (entry.isDirectory) {
                    require(zip.read() == -1)
                    Files.createDirectories(path)
                } else {
                    Files.createDirectories(path.parent)
                    Files.newOutputStream(path, CREATE_NEW).use { output ->
                        while (true) {
                            val n = zip.read(buffer)
                            if (n < 0) break
                            budget -= n
                            require(budget >= 0)
                            output.write(buffer, 0, n)
                        }
                    }
                }
            }
        }
    }

    private fun jars(folder: File) = folder.listFiles().orEmpty().filter {
        it.name.endsWith(".jar") && it.isFile
    }.sortedBy { it.name }

    fun fingerprint(folder: File): String {
        val files = jars(folder)
        require(files.isNotEmpty())
        return DigestUtils.sha256Hex(files.joinToString("\n") { jar ->
            require(!Files.isSymbolicLink(jar.toPath()))
            JarFile(jar).use { file ->
                val path = file.manifest?.mainAttributes?.getValue("Class-Path")
                require(path.isNullOrBlank() || path.split(" ").all { ref -> files.any { it.name == ref } })
            }
            jar.name + ":" + jar.inputStream().use { DigestUtils.sha256Hex(it) }
        })
    }

    private val trust by lazy { Preferences.userRoot().node("app/termora/plugin-trust") }
    private fun key(id: String) = DigestUtils.sha256Hex(Application.getBaseDataDir().canonicalPath + "/" + id)

    fun approved(id: String, folder: File): Boolean {
        val hash = fingerprint(folder)
        if (trust.get(key(id), null) == hash) return true
        var accepted = false
        val ask = Runnable {
            accepted = JOptionPane.showOptionDialog(null,
                "Unverified or modified plugin: $id\nSHA-256: $hash\n" +
                    "This plugin can access your passwords and keys. Only trust code you have verified.",
                "Termora — Plugin security", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE,
                null, arrayOf("Trust this version", "Skip"), "Skip") == 0
        }
        if (SwingUtilities.isEventDispatchThread()) ask.run() else SwingUtilities.invokeAndWait(ask)
        if (accepted) trust.put(key(id), hash)
        return accepted
    }

    fun install(folder: File, id: String, version: String) {
        require(validId(id))
        val descriptors = jars(folder).mapNotNull { jar ->
            JarFile(jar).use {
                val entry = it.getJarEntry("META-INF/plugin.xml") ?: return@use null
                PluginXmlParser.parse(bounded(it.getInputStream(entry)).inputStream(), null, null)
            }
        }
        require(descriptors.single().let { it.id == id && it.version.toString() == version })
        val root = PluginManager.getInstance().getPluginDirectory().toPath()
        Files.createDirectories(root)
        val target = root.resolve(id)
        require(!Files.isSymbolicLink(target))
        val dest = if (Files.exists(target)) target.resolve("updated") else target
        require(!Files.isSymbolicLink(dest))
        val staged = Files.createTempDirectory(Application.getBaseDataDir().toPath(), "install-")
        try {
            for (file in jars(folder)) Files.copy(file.toPath(), staged.resolve(file.name))
            val hash = fingerprint(staged.toFile())
            if (dest != target && Files.exists(dest)) org.apache.commons.io.FileUtils.deleteDirectory(dest.toFile())
            Files.move(staged, dest)
            trust.put(key(id), hash)
        } finally {
            staged.toFile().deleteRecursively()
        }
    }
}
