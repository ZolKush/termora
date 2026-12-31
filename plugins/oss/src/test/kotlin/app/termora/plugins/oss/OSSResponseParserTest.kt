package app.termora.plugins.oss

import com.aliyun.oss.common.comm.ResponseMessage
import com.aliyun.oss.common.parser.JAXBResponseParser
import com.aliyun.oss.internal.model.OSSErrorResult
import kotlin.test.Test
import kotlin.test.assertEquals

class OSSResponseParserTest {
    @Test
    fun parsesErrorResponseWithBundledJaxbProvider() {
        // The SDK loads its javax.xml.bind provider at runtime, even when compilation succeeds.
        val response = ResponseMessage(null)
        val xml = "<Error><Code>NoSuchBucket</Code><Message>Example</Message></Error>"
        xml.byteInputStream().use { input ->
            response.setContent(input)
            val error = JAXBResponseParser(OSSErrorResult::class.java).parse(response) as OSSErrorResult
            assertEquals("NoSuchBucket", error.Code)
        }
    }
}
