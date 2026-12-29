package app.termora.terminal


class DeviceControlStringProcessor(terminal: Terminal, reader: TerminalReader) : AbstractProcessor(terminal, reader) {


    private val systemCommandSequence = SystemCommandSequence()

    override fun process(ch: Char): ProcessorState {
        // 回退回去，然后重新读取出来
        reader.addFirst(ch)

        do {

            if (systemCommandSequence.process(reader.read())) {
                break
            }

            // 如果没有检测到结束，那么退出重新来
            if (reader.isEmpty()) {
                return TerminalState.DCS
            }

        } while (reader.isNotEmpty())

        systemCommandSequence.reset()
        return TerminalState.READY
    }
}
