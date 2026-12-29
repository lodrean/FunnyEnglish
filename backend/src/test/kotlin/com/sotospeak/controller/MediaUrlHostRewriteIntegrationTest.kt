package com.sotospeak.controller

import com.fasterxml.jackson.databind.ObjectMapper
import com.sotospeak.entity.speaking.Library
import com.sotospeak.entity.speaking.SpeakingQuestion
import com.sotospeak.entity.speaking.Topic
import com.sotospeak.entity.speaking.Video
import com.sotospeak.repository.speaking.LibraryRepository
import com.sotospeak.repository.speaking.TopicRepository
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.http.HttpHeaders
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.context.TestPropertySource
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.transaction.annotation.Transactional

/**
 * bd FunnyEnglish-0d5: при app.s3.public-url-follows-request-host=true хост media-URL берётся из
 * Host-заголовка запроса (allowlist), а кэш публичного контента не «замораживает» хост первого клиента.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(
    properties = [
        "app.s3.public-url=http://localhost:9100/sotospeak",
        "app.s3.public-url-follows-request-host=true",
        "app.s3.public-host-allowlist=localhost,10.0.2.2",
    ]
)
@Transactional
class MediaUrlHostRewriteIntegrationTest {
    private val configured = "http://localhost:9100/sotospeak"
    private val emulator = "10.0.2.2:8080"
    private val browser = "localhost:8080"

    @Autowired
    private lateinit var mockMvc: MockMvc

    @Autowired
    private lateinit var objectMapper: ObjectMapper

    @Autowired
    private lateinit var libraryRepository: LibraryRepository

    @Autowired
    private lateinit var topicRepository: TopicRepository

    private lateinit var topicId: java.util.UUID

    @BeforeEach
    fun seed() {
        val library = libraryRepository.save(
            Library(title = "Everyday Life", isPublished = true, coverUrl = "/media/cover.png")
        )
        val topic = Topic(title = "My Morning Routine", isPublished = true)
        library.addTopic(topic)
        topic.video = Video(
            topic = topic,
            // относительный — как хранит миграция x3h
            videoUrl = "/speaking/videos/v.mp4",
            // абсолютный под публичной базой — как пишет StorageService.uploadFile
            subtitleUrl = "$configured/speaking/subtitles/s.vtt",
            durationSeconds = 95
        )
        topic.addQuestion(SpeakingQuestion(text = "What time do you wake up?", displayOrder = 0))
        topicId = topicRepository.save(topic).id!!
    }

    private data class Answer(val coverUrl: String, val etag: String)

    private fun libraries(host: String): Answer {
        val response = mockMvc.get("/public/speaking/libraries") { header(HttpHeaders.HOST, host) }
            .andExpect { status { isOk() } }
            .andReturn().response
        val coverUrl = objectMapper.readTree(response.contentAsString)
            .first { it["title"].asText() == "Everyday Life" }["coverUrl"].asText()
        return Answer(coverUrl, response.getHeader("ETag")!!)
    }

    @Test
    fun mediaUrlsFollowRequestHostWithoutCrossHostLeakage() {
        val fromEmulator = libraries(emulator)
        val fromBrowser = libraries(browser)

        assertEquals("http://10.0.2.2:9100/sotospeak/media/cover.png", fromEmulator.coverUrl)
        assertEquals("$configured/media/cover.png", fromBrowser.coverUrl)
        assertNotEquals(fromBrowser.etag, fromEmulator.etag)
        // сразу за браузером — снова хост запроса, а не первого клиента
        assertEquals("http://10.0.2.2:9100/sotospeak/media/cover.png", libraries(emulator).coverUrl)
    }

    @Test
    fun topicMediaFollowRequestHost() {
        mockMvc.get("/public/speaking/topics/$topicId") { header(HttpHeaders.HOST, emulator) }
            .andExpect {
                status { isOk() }
                jsonPath("$.video.videoUrl") { value("http://10.0.2.2:9100/sotospeak/speaking/videos/v.mp4") }
                jsonPath("$.video.subtitleUrl") { value("http://10.0.2.2:9100/sotospeak/speaking/subtitles/s.vtt") }
            }
        mockMvc.get("/public/speaking/topics/$topicId") { header(HttpHeaders.HOST, browser) }
            .andExpect { jsonPath("$.video.videoUrl") { value("$configured/speaking/videos/v.mp4") } }
    }

    @Test
    fun hostOutsideAllowlistGetsConfiguredMediaHost() {
        assertEquals("$configured/media/cover.png", libraries("evil.example:8080").coverUrl)
    }
}
