package com.glavsoft.viewer.swing.ssh

import app.termora.Host
import app.termora.Tunneling
import app.termora.plugin.internal.ssh.SshClients
import com.glavsoft.viewer.settings.ConnectionParams
import com.glavsoft.viewer.swing.ConnectionErrorException
import org.apache.sshd.client.SshClient
import org.apache.sshd.client.session.ClientSession
import java.awt.Component
import java.awt.Window
import java.io.File
import javax.swing.SwingUtilities

internal class TermoraSshConnectionManager(parent: Component?) : SshConnectionManager(parent) {
    private var client: SshClient? = null
    private var session: ClientSession? = null

    override fun initSshEngine() = closeConnection()
    override fun addIdentityFile(keyFile: File) = Unit // Use Termora's key manager.
    override fun isConnected() = session?.isOpen == true

    override fun makeConnectionAndGetPort(params: ConnectionParams): Int {
        val owner = parent as? Window ?: parent?.let(SwingUtilities::getWindowAncestor)
            ?: throw ConnectionErrorException("SSH requires an interactive window")
        val tunnel = Tunneling(sourceHost = "127.0.0.1", destinationHost = params.hostName,
            destinationPort = params.portNumber)
        val host = Host(name = params.sshHostName, host = params.sshHostName, port = params.sshPortNumber,
            username = params.sshUserName, protocol = "SSH", tunnelings = listOf(tunnel))
        try {
            val ssh = SshClients.openClient(host, owner).also { client = it }
            val connection = SshClients.openSession(host, ssh).also { session = it }
            return SshClients.openTunneling(connection, host, tunnel).port
        } catch (e: Exception) {
            closeConnection()
            throw ConnectionErrorException("SSH tunnel failed: " + e.javaClass.simpleName)
        }
    }

    override fun closeConnection() {
        session?.close(true)
        client?.close(true)
        session = null
        client = null
    }
}
