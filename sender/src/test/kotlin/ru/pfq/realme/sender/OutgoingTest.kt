package ru.pfq.realme.sender

import org.junit.jupiter.api.io.TempDir
import org.springframework.http.HttpStatus
import ru.pfq.realme.archive.Package
import ru.pfq.realme.protocol.FrameCodec
import java.nio.file.Path
import java.util.zip.ZipInputStream
import kotlin.io.path.outputStream
import kotlin.io.path.readBytes
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertNull

class OutgoingTest {
    @TempDir
    lateinit var dir: Path

    private fun properties(maxChunks: Int = 10_000) = RealmeProperties(dir, maxChunks)
    private val files = mapOf(
        "проект/Main.kt" to "fun main() {}".toByteArray(),
        "проект/данные.bin" to Random.nextBytes(20_000),
        "проект/пусто.txt" to ByteArray(0),
    )

    // Собирает пакет из кадров: шум (index == null) декодируется в null и пропускается.
    private fun reassemble(service: OutgoingService, info: OutgoingInfo, order: List<Int?>): Path {
        val chunks = arrayOfNulls<ByteArray>(info.totalChunks)
        for (text in service.frames(info.id, order)) {
            val frame = FrameCodec.decode(text) ?: continue
            chunks[frame.index] = frame.payload
        }
        val pkg = dir.resolve("reassembled")
        pkg.outputStream().use { out -> chunks.forEach { out.write(it!!) } }
        return pkg
    }

    @Test
    fun `папка проходит путь чанки и собирается обратно`() {
        val service = OutgoingService(properties())
        val id = service.create("проект")
        files.forEach { (path, content) -> service.addFile(id, path, content.inputStream()) }
        val info = service.finish(id, 500)

        // вперемешку, с шумом между чанками
        val order = (0 until info.totalChunks).flatMap { listOf<Int?>(it, null) }.shuffled()
        val archive = dir.resolve("archive.zip")
        Package.read(reassemble(service, info, order).let { java.nio.file.Files.newInputStream(it) }, archive)

        val unpacked = buildMap {
            ZipInputStream(archive.readBytes().inputStream()).use { zip ->
                generateSequence { zip.nextEntry }.forEach { put(it.name, zip.readBytes()) }
            }
        }
        assertEquals(files.keys, unpacked.keys)
        files.forEach { (path, content) -> assertContentEquals(content, unpacked[path]) }
        assertEquals("проект.zip", info.name)
    }

    @Test
    fun `готовый архив уходит байт в байт и со своим именем`() {
        val service = OutgoingService(properties())
        val archive = Random.nextBytes(12_345)
        val id = service.create("исходники.tar.gz")
        service.uploadArchive(id, archive.inputStream())
        assertFailsWith<ApiException> { service.addFile(id, "a", "x".byteInputStream()) }
        val info = service.finish(id, 700)
        assertEquals("исходники.tar.gz", info.name)

        val out = dir.resolve("out")
        Package.read(java.nio.file.Files.newInputStream(reassemble(service, info, (0 until info.totalChunks).toList())), out)
        assertContentEquals(archive, out.readBytes())
    }

    @Test
    fun `шум и соль одинакового вида, но код каждый раз другой`() {
        val service = OutgoingService(properties())
        val info = run {
            val id = service.create("x")
            service.uploadArchive(id, Random.nextBytes(3000).inputStream())
            service.finish(id, 600)
        }
        val (a, b) = service.frames(info.id, listOf(0, 0))
        assertNotEquals(a, b)
        assertContentEquals(FrameCodec.decode(a)!!.payload, FrameCodec.decode(b)!!.payload)

        val noise = service.frames(info.id, listOf(null)).single()
        assertNull(FrameCodec.decode(noise))
        assertEquals(a.length, noise.length)
    }

    @Test
    fun `слишком большой архив и неверные пути отклоняются`() {
        val small = OutgoingService(properties(maxChunks = 5))
        val id = small.create("x")
        small.uploadArchive(id, Random.nextBytes(10_000).inputStream())
        assertEquals(HttpStatus.CONTENT_TOO_LARGE, assertFailsWith<ApiException> { small.finish(id, 200) }.status)

        val service = OutgoingService(properties())
        val f = service.create("y")
        for (path in listOf("../a", "/etc/passwd", "a/../../b", "a//b", "..\\a", "")) {
            assertFailsWith<ApiException>(path) { service.addFile(f, path, "x".byteInputStream()) }
        }
        service.addFile(f, "a", "x".byteInputStream())
        assertFailsWith<ApiException> { service.addFile(f, "a", "x".byteInputStream()) }
    }
}
