package app.termora

import org.apache.sshd.client.config.hosts.HostConfigEntry
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals

class HostConfigEntryTest {
    @Test
    fun readsHostSettingsFromOpenSshConfig(@TempDir directory: Path) {
        val config = directory.resolve("config")
        config.writeText(
            """
            Host staging
                HostName staging.example.org
                User deploy
                Port 2222
            """.trimIndent()
        )

        val entry = HostConfigEntry.readHostConfigEntries(config).single()
        assertEquals("staging", entry.host)
        assertEquals("staging.example.org", entry.hostName)
        assertEquals("deploy", entry.username)
        assertEquals(2222, entry.port)
    }
}
