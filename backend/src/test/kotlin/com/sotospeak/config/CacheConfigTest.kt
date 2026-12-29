package com.sotospeak.config

import com.github.benmanes.caffeine.cache.Cache
import com.sotospeak.service.MediaUrlService
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.springframework.cache.caffeine.CaffeineCache
import org.springframework.cache.support.NoOpCache

/** Кэши с абсолютными media-URL обходятся, пока база URL зависит от Host запроса (bd FunnyEnglish-0d5). */
class CacheConfigTest {
    private val allCaches = setOf(
        "categories", "tests", "userProfiles", "leaderboard", "testDetails",
        SPEAKING_PUBLIC_LIBRARIES, SPEAKING_PUBLIC_TOPICS, SPEAKING_PUBLIC_TOPIC_DETAILS
    )

    @Test
    fun keepsEveryCacheWhenMediaHostIsConfigured() {
        val mediaUrls = MediaUrlService("http://minio:9000", "http://localhost:9100/sotospeak")
        val manager = CacheConfig().cacheManager(mediaUrls)

        assertEquals(allCaches, manager.cacheNames.toSet())
        assertTrue(manager.cacheNames.all { manager.getCache(it) is CaffeineCache })
    }

    @Test
    fun bypassesMediaUrlCachesWhenMediaHostFollowsRequest() {
        val mediaUrls = MediaUrlService("http://minio:9000", "http://localhost:9100/sotospeak", true, "10.0.2.2")
        val manager = CacheConfig().cacheManager(mediaUrls)

        assertEquals(allCaches, manager.cacheNames.toSet())
        val (bypassed, kept) = manager.cacheNames.partition { it in MEDIA_URL_CACHES }
        assertEquals(MEDIA_URL_CACHES, bypassed.toSet())
        assertTrue(bypassed.all { manager.getCache(it) is NoOpCache })
        assertTrue(kept.all { manager.getCache(it)?.nativeCache is Cache<*, *> })
    }
}
