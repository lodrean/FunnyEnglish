package com.sotospeak.service

import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.springframework.http.HttpHeaders
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.web.context.request.RequestContextHolder
import org.springframework.web.context.request.ServletRequestAttributes

/**
 * media-URL на выдаче (BUG-004 → bd FunnyEnglish-0d5): база — настроенный S3_PUBLIC_URL;
 * в режиме follow-host хост базы подменяется хостом запроса из allowlist.
 */
@Suppress("TooManyFunctions")
class MediaUrlServiceTest {
    private val endpoint = "http://minio:9000"
    private val configured = "http://localhost:9100/sotospeak"

    @AfterEach
    fun tearDown() {
        RequestContextHolder.resetRequestAttributes()
    }

    private fun service(
        followsHost: Boolean = false,
        allowlist: String = "",
        publicUrl: String = configured
    ) = MediaUrlService(endpoint, publicUrl, followsHost, allowlist)

    private fun requestFrom(host: String?) {
        if (host == null) {
            RequestContextHolder.resetRequestAttributes()
        } else {
            RequestContextHolder.setRequestAttributes(
                ServletRequestAttributes(MockHttpServletRequest().apply { addHeader(HttpHeaders.HOST, host) })
            )
        }
    }

    @Test
    fun prefixesRelativePathWithConfiguredBase() {
        requestFrom("10.0.2.2:8080")
        assertEquals("$configured/media/a.png", service().normalize("/media/a.png"))
    }

    @Test
    fun keepsConfiguredBaseWithoutRequest() {
        requestFrom(null)
        val service = service(followsHost = true, allowlist = "localhost, 10.0.2.2")
        assertEquals("$configured/media/a.png", service.normalize("/media/a.png"))
    }

    @Test
    fun followsAllowlistedRequestHost() {
        requestFrom("10.0.2.2:8080")
        val service = service(followsHost = true, allowlist = "localhost,10.0.2.2")
        assertEquals("http://10.0.2.2:9100/sotospeak/media/a.png", service.normalize("/media/a.png"))
    }

    @Test
    fun keepsConfiguredBaseForHostOutsideAllowlist() {
        requestFrom("evil.example:8080")
        val service = service(followsHost = true, allowlist = "localhost,10.0.2.2")
        assertEquals("$configured/media/a.png", service.normalize("/media/a.png"))
    }

    @Test
    fun followHostNeedsAllowlist() {
        requestFrom("10.0.2.2:8080")
        val withoutAllowlist = service(followsHost = true)
        assertFalse(withoutAllowlist.rewritesHost)
        assertEquals("$configured/media/a.png", withoutAllowlist.normalize("/media/a.png"))
        assertTrue(service(followsHost = true, allowlist = "10.0.2.2").rewritesHost)
    }

    @Test
    fun rebasesUrlUnderConfiguredPublicBase() {
        // так пишет StorageService.uploadFile: абсолютный URL с настроенным хостом попадает в БД
        requestFrom("10.0.2.2:8080")
        val stored = "$configured/speaking/submissions/u_1/abc.m4a"
        val service = service(followsHost = true, allowlist = "10.0.2.2")
        assertEquals("http://10.0.2.2:9100/sotospeak/speaking/submissions/u_1/abc.m4a", service.normalize(stored))
        assertEquals(stored, service().normalize(stored))
    }

    @Test
    fun rebasesInternalEndpointUrl() {
        // база без пути бакета: путь endpoint-URL переносится целиком (семантика BUG-004 без изменений)
        requestFrom("10.0.2.2:8080")
        val endpointUrl = "$endpoint/sotospeak/media/a.png"
        val bucketless = "http://localhost:9100"
        assertEquals(
            "http://10.0.2.2:9100/sotospeak/media/a.png",
            service(followsHost = true, allowlist = "10.0.2.2", publicUrl = bucketless).normalize(endpointUrl)
        )
        assertEquals(
            "http://localhost:9100/sotospeak/media/a.png",
            service(publicUrl = bucketless).normalize(endpointUrl)
        )
    }

    @Test
    fun leavesForeignUrlUntouched() {
        requestFrom("10.0.2.2:8080")
        val foreign = "https://cdn.example.com/a.png"
        assertEquals(foreign, service(followsHost = true, allowlist = "10.0.2.2").normalize(foreign))
    }

    @Test
    fun handlesIpv6RequestHost() {
        requestFrom("[::1]:8080")
        val service = service(followsHost = true, allowlist = "[::1]")
        assertEquals("http://[::1]:9100/sotospeak/media/a.png", service.normalize("/media/a.png"))
    }

    @Test
    fun wildcardEntryMatchesOneNumericLabel() {
        val service = service(followsHost = true, allowlist = "192.168.1.*")
        requestFrom("192.168.1.20:8080")
        assertEquals("http://192.168.1.20:9100/sotospeak/media/a.png", service.normalize("/media/a.png"))
        requestFrom("192.168.1.evil.com:8080")
        assertEquals("$configured/media/a.png", service.normalize("/media/a.png"))
    }

    @Test
    fun keepsSchemeAndOmitsPortWhenTemplateHasNone() {
        requestFrom("10.0.2.2")
        val service = service(followsHost = true, allowlist = "10.0.2.2", publicUrl = "https://media.example.com")
        assertEquals("https://10.0.2.2/media/a.png", service.normalize("/media/a.png"))
    }

    @Test
    fun returnsRelativePathWhenPublicBaseIsEmpty() {
        requestFrom("10.0.2.2:8080")
        val service = service(followsHost = true, allowlist = "10.0.2.2", publicUrl = "")
        assertEquals("/media/a.png", service.normalize("/media/a.png"))
    }
}
