package app.termora.actions

import app.termora.I18n
import java.awt.datatransfer.DataFlavor

class TerminalPasteAction : AnAction() {
    companion object {
        const val PASTE = "TerminalPaste"
    }


    init {
        putValue(SHORT_DESCRIPTION, I18n.getString("termora.actions.paste-to-terminal"))
        putValue(ACTION_COMMAND_KEY, PASTE)
    }

    override fun actionPerformed(evt: AnActionEvent) {
        val terminalPanel = evt.getData(DataProviders.TerminalPanel) ?: return
        val systemClipboard = terminalPanel.toolkit.systemClipboard
        if (systemClipboard.isDataFlavorAvailable(DataFlavor.stringFlavor)) {
            val text = systemClipboard.getData(DataFlavor.stringFlavor)
            if (text is String) {
                terminalPanel.paste(text)
            }
        }
        evt.consume()
    }


}
