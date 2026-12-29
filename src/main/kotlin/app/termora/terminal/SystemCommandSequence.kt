package app.termora.terminal

class SystemCommandSequence {
    private val command = StringBuilder()
    private var discarded = false
    private var escape = false

    // Discard the whole oversized sequence up to its terminator, never act on a prefix.
    fun process(c: Char): Boolean {
        if (c == '\u0018' || c == '\u001a') {
            discarded = true
            return true
        }
        if (c == ControlCharacters.BEL || c == ControlCharacters.ST) return true
        if (escape && c == '\\') {
            if (command.isNotEmpty()) command.deleteAt(command.lastIndex)
            return true
        }
        escape = c == ControlCharacters.ESC
        if (command.length >= 1024 * 1024) discarded = true
        if (!discarded) command.append(c)
        return false
    }

    fun getCommand(): String = if (discarded) "" else command.toString()

    fun reset() {
        command.clear()
        escape = false
        discarded = false
    }
}
