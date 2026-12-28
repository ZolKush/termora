package app.termora.plugin.internal.plugin

import app.termora.plugin.PluginDescriptor
import app.termora.restore
import app.termora.save
import app.termora.setupAntialiasing
import com.formdev.flatlaf.FlatLaf
import com.formdev.flatlaf.util.UIScale
import com.github.weisj.jsvg.SVGDocument
import com.github.weisj.jsvg.parser.SVGLoader
import com.github.weisj.jsvg.parser.LoaderContext
import com.github.weisj.jsvg.parser.resources.ResourcePolicy
import app.termora.plugin.PluginFiles
import app.termora.SafeXml
import java.awt.Component
import java.awt.Graphics
import java.awt.Graphics2D
import java.io.InputStream
import javax.swing.Icon

class PluginSVGIcon(input: InputStream, dark: InputStream? = null) : Icon {

    private fun load(input: InputStream): SVGDocument? = runCatching {
        val bytes = PluginFiles.bounded(input, 256 * 1024)
        SafeXml.builder().parse(bytes.inputStream())
        val context = LoaderContext.builder().externalResourcePolicy(ResourcePolicy.DENY_ALL).build()
        SVGLoader().load(bytes.inputStream(), null, context)
    }.getOrNull()

    private val document = load(input)
    private val darkDocument = dark?.let { load(it) }

    override fun getIconHeight(): Int {
        return 32
    }

    override fun getIconWidth(): Int {
        return 32
    }

    override fun paintIcon(c: Component?, g: Graphics, x: Int, y: Int) {
        if (g is Graphics2D) {
            runCatching {
                if (FlatLaf.isLafDark() && darkDocument != null) {
                    paint(darkDocument, g, x, y)
                } else if (document != null) {
                    paint(document, g, x, y)
                } else {
                    PluginDescriptor.defaultIcon.paintIcon(c, g, x, y)
                }
            }
        }
    }

    private fun paint(document: SVGDocument, g: Graphics2D, x: Int, y: Int) {
        g.save()
        setupAntialiasing(g)

        g.translate(x, y)
        g.clipRect(0, 0, iconWidth, iconHeight)
        UIScale.scaleGraphics(g)

        if (iconWidth > 0 || iconHeight > 0) {
            val svgSize = document.size()
            val sx = (if (iconWidth > 0) iconWidth / svgSize.width else 1f).toDouble()
            val sy = (if (iconHeight > 0) iconHeight / svgSize.height else 1f).toDouble()
            if (sx != 1.0 || sy != 1.0) g.scale(sx, sy)
        }

        document.render(null, g)

        g.restore()
    }
}
