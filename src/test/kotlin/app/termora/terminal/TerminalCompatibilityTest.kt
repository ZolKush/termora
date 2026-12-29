package app.termora.terminal

import app.termora.terminal.panel.TerminalPanel
import java.awt.event.KeyEvent
import kotlin.test.*

class TerminalCompatibilityTest {
    @Test
    fun colorsAndModifiers() {
        val terminal = VisualTerminal()
        terminal.write("\u001b[38;2;0;0;1;48;2;0;0;0m")
        val style = terminal.getTerminalModel().getData(DataKey.TextStyle)
        assertTrue(style.fgRgb && style.bgRgb)
        assertEquals(1, style.foreground)
        assertEquals(0, style.background)
        terminal.write("\u001b[31;49m")
        val reset = terminal.getTerminalModel().getData(DataKey.TextStyle)
        assertFalse(reset.fgRgb || reset.bgRgb)
        val encoder = terminal.getKeyEncoder()
        assertEquals("\u001b[1;3A", encoder.encode(TerminalKeyEvent(KeyEvent.VK_UP, TerminalEvent.ALT_MASK)))
        assertEquals("\b", encoder.encode(TerminalKeyEvent(KeyEvent.VK_BACK_SPACE, TerminalEvent.CTRL_MASK)))
    }

    @Test
    fun graphemesStayTogether() {
        val line = TerminalLine()
        line.write(0, CharBuffer("中👩‍💻🇰🇷X", TextStyle.Default))
        assertEquals(listOf(2, 2, 2, 1), line.characters().map { it.third })
        assertEquals("👩‍💻🇰🇷", line.slice(2, 6).getText())
        line.write(1, CharBuffer("a", TextStyle.Default))
        assertEquals(" a👩‍💻🇰🇷X", line.getText())
        line.eraseChars(2, 1, TextStyle.Default)
        assertEquals(" a  🇰🇷X", line.getText())
        val terminal = VisualTerminal()
        terminal.getTerminalModel().resize(10, 10)
        terminal.write("123456789中X")
        assertEquals("123456789", terminal.getDocument().getScreenLine(1).getText())
        assertEquals("中X", terminal.getDocument().getScreenLine(2).getText())
    }

    @Test
    fun recoverFromMalformedSequences() {
        val terminal = VisualTerminal()
        terminal.write("\u001b]52;c;!!\u0007\u001bPignored\u001b")
        terminal.write("\\\u001b[38;2;1mOK")
        assertEquals("OK", terminal.getDocument().getScreenLine(1).getText())
        assertEquals("a[201~\rb", TerminalPanel.filterBracketedPaste("a\u001b[201~\rb\u009b"))
    }
}
