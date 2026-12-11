package io.github.bayang.jelu.security

import io.github.bayang.jelu.utils.secureDocumentBuilder
import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.xml.sax.SAXParseException

/**
 * Plain XML (as DNB SRU sends it) must still parse, while documents with a DOCTYPE (XXE, entity bombs) are refused.
 */
class XmlParsingTest {
    @Test
    fun plainXmlIsParsed() {
        val xml = """<searchRetrieveResponse><records><record type="Bibliographic"/></records></searchRetrieveResponse>"""
        val doc = secureDocumentBuilder().parse(xml.byteInputStream())
        Assertions.assertEquals(1, doc.getElementsByTagName("record").length)
    }

    @Test
    fun externalEntityIsRejected() {
        // trimIndent drops the blank first line, so the XML declaration stays at the very start
        val xml =
            """
            <?xml version="1.0"?>
            <!DOCTYPE r [<!ENTITY xxe SYSTEM "file:///etc/passwd">]>
            <r>&xxe;</r>
            """.trimIndent()
        assertThrows<SAXParseException> { secureDocumentBuilder().parse(xml.byteInputStream()) }
    }
}
