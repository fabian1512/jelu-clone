package io.github.bayang.jelu.security

import io.github.bayang.jelu.errors.JeluException
import io.github.bayang.jelu.utils.validateDownloadUrl
import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

/**
 * SSRF protection for server side downloads. Only IP literals are used, so no DNS lookup is needed.
 */
class UrlValidationTest {
    private val port = 11111

    @Test
    fun internalCoverProxyOnOwnPortIsAllowed() {
        val uri = validateDownloadUrl("http://localhost:$port/api/v1/dnb-cover/9783423214124", port)
        Assertions.assertEquals("/api/v1/dnb-cover/9783423214124", uri.path)
    }

    @Test
    fun internalCoverProxyOnOtherPortIsRejected() {
        assertThrows<JeluException> { validateDownloadUrl("http://localhost:8080/api/v1/dnb-cover/9783423214124", port) }
    }

    @Test
    fun otherLocalApiPathsAreRejected() {
        assertThrows<JeluException> { validateDownloadUrl("http://localhost:$port/api/v1/users", port) }
        assertThrows<JeluException> { validateDownloadUrl("http://127.0.0.1:$port/api/v1/dnb-cover/../users", port) }
    }

    @Test
    fun loopbackIsRejectedWithoutInternalPort() {
        assertThrows<JeluException> { validateDownloadUrl("http://localhost:$port/api/v1/dnb-cover/9783423214124") }
    }

    @Test
    fun privateAndReservedAddressesAreRejected() {
        listOf(
            "http://10.0.0.1/cover.jpg",
            "http://192.168.0.10/cover.jpg",
            "http://172.16.5.5/cover.jpg",
            "http://169.254.169.254/latest/meta-data",
            "http://100.64.0.1/cover.jpg",
            "http://[fd00::1]/cover.jpg",
            "http://[::1]/cover.jpg",
            "http://0.0.0.0/cover.jpg",
        ).forEach { url ->
            assertThrows<JeluException>(url) { validateDownloadUrl(url, port) }
        }
    }

    @Test
    fun nonHttpSchemesAreRejected() {
        assertThrows<JeluException> { validateDownloadUrl("file:///etc/passwd", port) }
        assertThrows<JeluException> { validateDownloadUrl("ftp://93.184.215.14/cover.jpg", port) }
    }

    @Test
    fun publicAddressIsAllowed() {
        val uri = validateDownloadUrl("https://93.184.215.14/cover.jpg", port)
        Assertions.assertEquals("93.184.215.14", uri.host)
    }
}
