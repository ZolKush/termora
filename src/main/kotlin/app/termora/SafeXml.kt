package app.termora

import org.dom4j.io.SAXReader
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory

object SafeXml {
    private const val DTD = "http://apache.org/xml/features/disallow-doctype-decl"
    private const val GENERAL = "http://xml.org/sax/features/external-general-entities"
    private const val PARAMETER = "http://xml.org/sax/features/external-parameter-entities"
    private const val LOAD = "http://apache.org/xml/features/nonvalidating/load-external-dtd"

    fun builder() = DocumentBuilderFactory.newDefaultInstance().apply {
        setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true)
        setFeature(DTD, true)
        setFeature(GENERAL, false)
        setFeature(PARAMETER, false)
        setFeature(LOAD, false)
        setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "")
        setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "")
        isExpandEntityReferences = false
        isXIncludeAware = false
    }.newDocumentBuilder()

    fun reader() = SAXReader().apply {
        setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true)
        setFeature(DTD, true)
        setFeature(GENERAL, false)
        setFeature(PARAMETER, false)
        setFeature(LOAD, false)
    }
}
