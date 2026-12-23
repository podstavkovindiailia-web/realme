package ru.pfq.realme.receiver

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
import ru.pfq.realme.archive.Manifest
import ru.pfq.realme.archive.Package
import ru.pfq.realme.protocol.Frame
import ru.pfq.realme.protocol.FrameCodec
import tools.jackson.databind.json.JsonMapper
import java.nio.file.Path
import kotlin.io.path.readBytes
import kotlin.io.path.writeBytes
import kotlin.random.Random
import kotlin.test.Test

@SpringBootTest
@AutoConfigureMockMvc
class ApiTest(@Autowired val mvc: MockMvc, @Autowired val json: JsonMapper) {
    @Test
    fun `приёмник собирает архив из присланных кадров`(@TempDir tmp: Path) {
        val id = FrameCodec.idToHex(Random.nextBytes(8))
        val bytes = Random.nextBytes(3000)
        val archive = tmp.resolve("a").also { it.writeBytes(bytes) }
        val pkg = tmp.resolve("p")
        Package.write(archive, Manifest("файл.zip", 3000, Package.sha256(archive)), pkg)
        val data = pkg.readBytes()
        val chunk = 400
        val total = (data.size + chunk - 1) / chunk
        val frames = (0 until total).map {
            val payload = data.copyOfRange(it * chunk, minOf(it * chunk + chunk, data.size))
            FrameCodec.encode(Frame(id, it, total, chunk, payload), Random.nextBytes(FrameCodec.SALT_SIZE))
        }.shuffled()

        mvc.get("/api/incoming/$id/archive").andExpect { status { isNotFound() } }
        mvc.post("/api/incoming/frames") {
            contentType = MediaType.APPLICATION_JSON
            content = json.writeValueAsString(ReceiveRequest(frames))
        }.andExpect {
            status { isOk() }
            jsonPath("$.transfers[0].status") { value("READY") }
        }
        mvc.get("/api/incoming").andExpect { jsonPath("$[0].name") { value("файл.zip") } }
        mvc.get("/api/incoming/$id/archive").andExpect {
            status { isOk() }
            header { longValue("Content-Length", 3000) }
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
