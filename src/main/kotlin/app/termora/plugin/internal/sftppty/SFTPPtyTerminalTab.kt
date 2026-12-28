package app.termora.plugin.internal.sftppty

import app.termora.*
import app.termora.database.DatabaseManager
import app.termora.keymgr.KeyManager
import app.termora.keymgr.OhKeyPairKeyPairProvider
import app.termora.plugin.internal.ssh.SshClients
import app.termora.terminal.*
import com.formdev.flatlaf.util.SystemInfo
import org.apache.commons.io.Charsets
import org.apache.commons.io.FileUtils
import org.apache.commons.io.IOUtils
import org.apache.commons.lang3.StringUtils
import org.apache.commons.lang3.SystemUtils
import org.apache.sshd.client.SshClient
import org.apache.sshd.client.session.ClientSession
import org.apache.sshd.common.config.keys.writer.openssh.OpenSSHKeyPairResourceWriter
import org.apache.sshd.common.util.net.SshdSocketAddress
import java.io.File
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import javax.swing.Icon
import javax.swing.SwingUtilities

class SFTPPtyTerminalTab(windowScope: WindowScope, host: Host) : PtyHostTerminalTab(windowScope, host) {
    private val keyManager by lazy { KeyManager.Companion.getInstance() }
    private val tempFiles = mutableListOf<Path>()
    private var sshClient: SshClient? = null
    private var sshSession: ClientSession? = null
    private val sftpCommand get() = DatabaseManager.getInstance().sftp.sftpCommand
    private val defaultDirectory get() = DatabaseManager.getInstance().sftp.defaultDirectory
    private val owner get() = SwingUtilities.getWindowAncestor(terminalPanel)

    init {
        terminalPanel.dropFiles = true
    }

    companion object {
        val canSupports by lazy {
            val process = if (SystemInfo.isWindows) {
                ProcessBuilder("cmd.exe", "/c", "where", "sftp").start()
            } else {
                ProcessBuilder("which", "sftp").start()
            }
            process.waitFor()
            return@lazy process.exitValue() == 0
        }
    }

    override suspend fun openPtyConnector(): PtyConnector {

        val useJumpHosts = host.options.jumpHosts.isNotEmpty() || host.proxy.type != ProxyType.No
        val commands = mutableListOf(StringUtils.defaultIfBlank(sftpCommand, "sftp"))
        var host = this.host

        // 如果配置了跳板机或者代理，那么通过 SSH 的端口转发到本地
        if (useJumpHosts) {
            host = host.copy(
                tunnelings = listOf(
                    Tunneling(
                        type = TunnelingType.Local,
                        sourceHost = SshdSocketAddress.LOCALHOST_NAME,
                        destinationHost = SshdSocketAddress.LOCALHOST_NAME,
                        destinationPort = host.port,
                    )
                )
            )

            val sshClient = SshClients.openClient(host, owner).apply { sshClient = this }
            val sshSession = SshClients.openSession(host, sshClient).apply { sshSession = this }

            // 打开通道
            for (tunneling in host.tunnelings) {
                val address = SshClients.openTunneling(sshSession, host, tunneling)
                host = host.copy(
                    host = address.hostName,
                    port = address.port,
                )
            }
        }


        val knownHosts = File(Application.getBaseDataDir(), "known_hosts")
        commands.addAll(listOf("-o", "UserKnownHostsFile=\"${knownHosts.absolutePath.replace('\\', '/')}\"",
            "-o", "StrictHostKeyChecking=ask", "-o", "Compression=yes"))
        if (useJumpHosts) {
            val original = this.host
            require(original.host.none { it.isWhitespace() || it.isISOControl() || it == '"' })
            val alias = if (original.port == 22) original.host else "[${original.host}]:${original.port}"
            commands.addAll(listOf("-o", "HostKeyAlias=$alias"))
        }
        if (host.options.extras["legacySsh"].toBoolean()) {
            commands.addAll(listOf("-o", "HostKeyAlgorithms=+ssh-rsa", "-o", "PubkeyAcceptedAlgorithms=+ssh-rsa",
                "-o", "KexAlgorithms=+diffie-hellman-group14-sha1,diffie-hellman-group-exchange-sha1,diffie-hellman-group1-sha1"))
        }
        commands.addAll(listOf("-F", "none"))

        // port
        commands.add("-P")
        commands.add(host.port.toString())

        // 设置认证信息
        setAuthentication(commands, host)


        commands.add("--")
        val envs = host.options.envs()
        if (envs.containsKey("CurrentDir")) {
            val currentDir = envs.getValue("CurrentDir")
            commands.add("${host.username}@${host.host}:${currentDir}")
        } else if (host.options.sftpDefaultDirectory.isNotBlank()) {
            commands.add("${host.username}@${host.host}:${host.options.sftpDefaultDirectory.trim()}")
        } else {
            commands.add("${host.username}@${host.host}")
        }

        val directory = FileUtils.getFile(StringUtils.defaultIfBlank(defaultDirectory, SystemUtils.USER_HOME))

        val winSize = terminalPanel.winSize()
        val ptyConnector = ptyConnectorFactory.createPtyConnector(
            commands = commands.toTypedArray(),
            rows = winSize.rows, cols = winSize.cols,
            env = host.options.envs(),
            charset = Charsets.toCharset(host.options.encoding, StandardCharsets.UTF_8),
            directory = if (directory.exists()) directory.absolutePath else SystemUtils.USER_HOME
        )

        return ptyConnector
    }

    private fun setAuthentication(commands: MutableList<String>, host: Host) {
        // 如果通过公钥连接
        if (host.authentication.type == AuthenticationType.PublicKey) {
            val ohKeyPair = keyManager.getOhKeyPair(host.authentication.password)
            if (ohKeyPair != null) {
                val keyPair = OhKeyPairKeyPairProvider.Companion.generateKeyPair(ohKeyPair)
                val privateKeyPath = Application.createSubTemporaryDir()
                val privateKeyFile = Files.createTempFile(privateKeyPath, Application.getName(), StringUtils.EMPTY)
                tempFiles.add(privateKeyPath)
                if (!SystemInfo.isWindows) {
                    Files.setPosixFilePermissions(privateKeyFile, java.nio.file.attribute.PosixFilePermissions.fromString("rw-------"))
                } else {
                    val acl = Files.getFileAttributeView(privateKeyFile, java.nio.file.attribute.AclFileAttributeView::class.java)
                    acl.acl = listOf(java.nio.file.attribute.AclEntry.newBuilder()
                        .setType(java.nio.file.attribute.AclEntryType.ALLOW).setPrincipal(acl.owner)
                        .setPermissions(java.nio.file.attribute.AclEntryPermission.entries.toSet()).build())
                }
                Files.newOutputStream(privateKeyFile)
                    .use { OpenSSHKeyPairResourceWriter.INSTANCE.writePrivateKey(keyPair, null, null, it) }
                commands.add("-i")
                commands.add(privateKeyFile.toFile().absolutePath)
            }
        }
    }

    override fun stop() {
        IOUtils.closeQuietly(sshSession)
        IOUtils.closeQuietly(sshClient)

        tempFiles.removeIf {
            FileUtils.deleteQuietly(it.toFile())
            true
        }

        super.stop()
    }

    override fun getIcon(): Icon {
        return Icons.fileFormat
    }

    override fun createReconnectTerminalTab(): TerminalTab {
        return SFTPPtyTerminalTab(windowScope, host)
    }

    override fun sendStartupCommand(ptyConnector: PtyConnector, bytes: ByteArray) {
        // Nothing
    }

    override fun loginScriptsPtyConnector(host: Host, ptyConnector: PtyConnector): PtyConnector {
        // Nothing
        return ptyConnector
    }

}
