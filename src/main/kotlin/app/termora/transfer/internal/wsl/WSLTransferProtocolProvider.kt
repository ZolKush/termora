package app.termora.transfer.internal.wsl

import app.termora.protocol.PathHandler
import app.termora.protocol.PathHandlerRequest
import app.termora.protocol.TransferProtocolProvider
import java.nio.file.FileSystems

internal class WSLTransferProtocolProvider : TransferProtocolProvider {
    companion object {
        val instance by lazy { WSLTransferProtocolProvider() }
        const val PROTOCOL = "wsl-file"

        internal fun validSegment(value: String) = value.isNotBlank() &&
            !value.endsWith('.') && !value.endsWith(' ') &&
            value.none { it.isISOControl() || it in "\\/:*?\"<>|" }
    }

    override fun isTransient(): Boolean {
        return true
    }

    override fun getProtocol(): String {
        return PROTOCOL
    }

    override fun createPathHandler(requester: PathHandlerRequest): PathHandler {
        val distributionName = requester.host.host
        val username = requester.host.username
        require(validSegment(distributionName))
        require(username.isBlank() || validSegment(username))
        val wslDistroRoot = FileSystems.getDefault().getPath("\\\\wsl.localhost\\$distributionName\\")
        val start = requester.host.options.extras["wslPath"].orEmpty().trim()
        val wslBasePath = if (start.isNotEmpty()) {
            require(start.startsWith('/'))
            start.split('/').filter { it.isNotEmpty() }.fold(wslDistroRoot) { path, part ->
                require(validSegment(part))
                path.resolve(part)
            }
        } else if (username.isNotBlank()) {
            if (username == "root") {
                wslDistroRoot.resolve("root")
            } else {
                wslDistroRoot.resolve("home").resolve(username)
            }
        } else {
            wslDistroRoot
        }
        return PathHandler(FileSystems.getDefault(), wslBasePath)
    }
}
