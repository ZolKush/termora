package app.termora

import app.termora.plugin.internal.ssh.SshClients
import org.apache.sshd.common.config.keys.PublicKeyEntry
import org.apache.sshd.common.file.virtualfs.VirtualFileSystemFactory
import org.apache.sshd.common.keyprovider.KeyPairProvider
import org.apache.sshd.server.SshServer
import org.apache.sshd.server.forward.AcceptAllForwardingFilter
import org.apache.sshd.sftp.client.impl.DefaultSftpClientFactory
import org.apache.sshd.sftp.server.SftpSubsystemFactory
import java.nio.file.Files
import java.security.KeyPairGenerator
import kotlin.test.*

class SFTPTest {
    private val key = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
    private val root = Files.createTempDirectory("termora-sftp")
    private val known = Application.getBaseDataDir().resolve("known_hosts")
    private val server = SshServer.setUpDefaultServer().apply {
        host = "127.0.0.1"
        port = 0
        keyPairProvider = KeyPairProvider.wrap(key)
        setPasswordAuthenticator { user, password, _ -> user == "user" && password == "sample" }
        subsystemFactories = listOf(SftpSubsystemFactory.Builder().build())
        fileSystemFactory = VirtualFileSystemFactory(root)
        forwardingFilter = AcceptAllForwardingFilter.INSTANCE
        start()
    }
    private val target = Host(name = "local", protocol = "SSH", host = server.host, port = server.port,
        username = "user", authentication = Authentication(AuthenticationType.Password, "sample"))

    @BeforeTest fun prepare() {
        check(Application.getBaseDataDir() == java.io.File(System.getenv("TERMORA_BASE_DATA_DIR")))
        known.writeText("[127.0.0.1]:${server.port} ${PublicKeyEntry.toString(key.public)}\n")
    }

    @AfterTest fun close() {
        server.stop(true)
        root.toFile().deleteRecursively()
    }

    @Test fun directAndForwarded() {
        val hop = target.copy(id = "jump")
        for (host in listOf(target, target.copy(options = target.options.copy(jumpHosts = listOf(hop.id))))) {
            SshClients.openClient(host).use { client ->
                assertFalse(client.keyExchangeFactories.any { it.name.endsWith("-sha1") })
                assertFalse(client.signatureFactories.any { it.name == "ssh-rsa" || it.name == "ssh-dss" })
                SshClients.connectRoute(host, client, mapOf(hop.id to hop)).use { session ->
                    DefaultSftpClientFactory.INSTANCE.createSftpFileSystem(session).use { fs ->
                        val file = fs.getPath("/sample.txt")
                        Files.writeString(file, "round trip")
                        assertEquals("round trip", Files.readString(file))
                        Files.delete(file)
                    }
                }
            }
        }
        val legacy = target.copy(options = target.options.copy(extras = mapOf("legacySsh" to "true")))
        SshClients.openClient(legacy).use { client ->
            assertTrue(client.keyExchangeFactories.any { it.name.endsWith("-sha1") })
        }
    }

    @Test fun rejectUnverifiedKeys() {
        val other = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        for (entry in listOf("", "[127.0.0.1]:${server.port} ${PublicKeyEntry.toString(other.public)}\n")) {
            known.writeText(entry)
            SshClients.openClient(target).use {
                assertFails { SshClients.openSession(target, it) }
                assertEquals(entry, known.readText())
            }
        }
    }
}
