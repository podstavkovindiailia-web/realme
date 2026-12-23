package ru.pfq.realme.server

import org.junit.jupiter.api.io.TempDir
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.http.MediaType
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post
import tools.jackson.databind.json.JsonMapper
import tools.jackson.module.kotlin.readValue
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals

@SpringBootTest
@AutoConfigureMockMvc
class ApiTest(@Autowired val mvc: MockMvc, @Autowired val json: JsonMapper) {
    private inline fun <reified T : Any> post(url: String, body: Any): T = json.readValue(
        mvc.post(url) {
            contentType = MediaType.APPLICATION_JSON
            content = json.writeValueAsString(body)
        }.andExpect { status { isOk() } }.andReturn().response.contentAsString,
    )

    @Test
    fun `полный путь через HTTP`() {
        val id = post<CreatedOutgoing>("/api/outgoing", CreateOutgoing("папка")).id
        mvc.post("/api/outgoing/$id/files") {
            param("path", "папка/a.txt")
            contentType = MediaType.APPLICATION_OCTET_STREAM
            content = "привет".toByteArray()
        }.andExpect { status { isOk() } }
        val sent = post<OutgoingInfo>("/api/outgoing/$id/finish", FinishOutgoing(100))
        val frames = post<FramesResponse>(
            "/api/outgoing/$id/frames", FramesRequest((0 until sent.totalChunks).shuffled()),
        ).frames

        mvc.get("/api/incoming/$id/archive").andExpect { status { isNotFound() } }
        val got = post<ReceiveResponse>("/api/incoming/frames", ReceiveRequest(frames)).transfers.single()
        assertEquals(IncomingStatus.READY, got.status)
        mvc.get("/api/incoming").andExpect {
            jsonPath("$[0].status") { value("READY") }
            jsonPath("$[0].name") { value("папка.zip") }
        }
        mvc.get("/api/incoming/$id/archive").andExpect {
            status { isOk() }
            header { longValue("Content-Length", sent.size) }
        }
    }

    @Test
    fun `ошибка приходит с понятным текстом`() {
        mvc.get("/api/outgoing/нет").andExpect {
            status { isNotFound() }
            jsonPath("$.message") { value("Передача не найдена, начните заново") }
        }
    }

    companion object {
        @TempDir
        @JvmStatic
        lateinit var dir: Path

        @DynamicPropertySource
        @JvmStatic
        fun properties(registry: DynamicPropertyRegistry) = registry.add("realme.data-dir") { dir.toString() }
    }
}
