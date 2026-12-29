package com.sotospeak.service

import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.http.HttpHeaders
import org.springframework.stereotype.Service
import org.springframework.web.context.request.RequestContextHolder
import org.springframework.web.context.request.ServletRequestAttributes
import java.net.URI

/**
 * Приводит media-URL из БД к публичной базе на выдаче (BUG-004): относительные `/media/…`
 * префиксуются `app.s3.public-url`, внутренние endpoint-URL и адреса под настроенной публичной
 * базой (так пишет StorageService.uploadFile) переписываются на неё же.
 *
 * Режим `app.s3.public-url-follows-request-host=true` (bd FunnyEnglish-0d5): хост базы подменяется
 * хостом из Host-заголовка запроса, если он есть в `app.s3.public-host-allowlist`, — один backend
 * отдаёт `localhost:9100` браузеру и `10.0.2.2:9100` Android-эмулятору. Схема, порт и путь базы
 * остаются настроенными; без запроса (фоновые задачи) или с хостом вне allowlist — настроенная база.
 */
@Service
class MediaUrlService(
    @Value("\${app.s3.endpoint}") private val endpoint: String,
    @Value("\${app.s3.public-url}") private val publicUrl: String,
    @Value("\${app.s3.public-url-follows-request-host:false}") private val followsRequestHost: Boolean = false,
    @Value("\${app.s3.public-host-allowlist:}") allowlist: String = "",
) {
    private val logger = LoggerFactory.getLogger(MediaUrlService::class.java)
    private val configuredBase: String = publicUrl.trim().trimEnd('/')
    private val template: URI? = runCatching { URI(configuredBase) }.getOrNull()
        ?.takeIf { it.scheme != null && it.rawAuthority != null && it.rawUserInfo == null && it.rawQuery == null }
    private val allowedHosts: List<String> = allowlist.split(',').map(String::trim).filter(String::isNotEmpty)

    /** База media-URL зависит от Host запроса → кэши с абсолютными URL отключаются (CacheConfig). */
    val rewritesHost: Boolean = followsRequestHost && allowedHosts.isNotEmpty()

    init {
        if (followsRequestHost && allowedHosts.isEmpty()) {
            logger.warn("app.s3.public-url-follows-request-host=true without app.s3.public-host-allowlist: " +
                "keeping the configured media host")
        }
    }

    fun normalize(url: String?): String? {
        if (url.isNullOrBlank()) {
            return url
        }

        val trimmed = url.trim()
        val publicBase = publicBase()
        if (publicBase.isEmpty()) {
            return trimmed
        }

        if (trimmed.startsWith("/")) {
            return "$publicBase$trimmed"
        }

        if (configuredBase.isNotEmpty() && trimmed.startsWith("$configuredBase/")) {
            return publicBase + trimmed.removePrefix(configuredBase)
        }

        val endpointBase = endpoint.trimEnd('/')
        if (endpointBase.isNotEmpty() && trimmed.startsWith(endpointBase)) {
            val suffix = trimmed.removePrefix(endpointBase)
            return "$publicBase$suffix"
        }

        return trimmed
    }

    private fun publicBase(): String {
        val host = requestHost()?.let(::allowedHostFor)
        val base = template
        if (!rewritesHost || host == null || base == null) {
            return configuredBase
        }
        val port = if (base.port >= 0) ":${base.port}" else ""
        return "${base.scheme}://$host$port${base.rawPath.trimEnd('/')}"
    }

    private fun requestHost(): String? {
        val request = (RequestContextHolder.getRequestAttributes() as? ServletRequestAttributes)?.request
        val header = request?.getHeader(HttpHeaders.HOST)?.trim().orEmpty()
        if (header.isEmpty()) {
            return null
        }
        return when {
            header.startsWith("[") -> header.substringBefore("]") + "]" // IPv6-литерал в скобках
            header.count { it == ':' } == 1 -> header.substringBefore(':') // имя или IPv4 с портом
            else -> header
        }
    }

    /** Точная запись allowlist (без учёта регистра) либо «префикс.*» — одна числовая метка на месте *. */
    private fun allowedHostFor(host: String): String? =
        allowedHosts.firstNotNullOfOrNull { entry ->
            when {
                entry.endsWith(".*") -> host.takeIf { matchesWildcard(it, entry.dropLast(1)) }
                host.equals(entry, ignoreCase = true) -> entry
                else -> null
            }
        }

    private fun matchesWildcard(host: String, prefix: String): Boolean =
        host.length > prefix.length && host.startsWith(prefix, ignoreCase = true) &&
            host.substring(prefix.length).all { it in '0'..'9' }
}
