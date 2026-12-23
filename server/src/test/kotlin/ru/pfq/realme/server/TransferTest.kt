package ru.pfq.realme.server

import org.junit.jupiter.api.io.TempDir
import org.springframework.http.HttpStatus
import ru.pfq.realme.protocol.Frame
import ru.pfq.realme.protocol.FrameCodec
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.ZipInputStream
import kotlin.io.path.readBytes
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull

class TransferTest {
    @TempDir
    lateinit var dir: Path

    private fun properties(maxChunks: Int = 10_000) = RealmeProperties(dir, maxChunks)
    private val files = mapOf(
        "проект/src/Main.kt" to "fun main() {}".toByteArray(),
        "проект/данные.bin" to Random.nextBytes(20_000),
        "проект/пустой.txt" to ByteArray(0),
    )

    private fun OutgoingService.prepare(chunkSize: Int = 500): OutgoingInfo {
        val id = create("проект")
        files.forEach { (path, content) -> addFile(id, path, content.inputStream()) }
        return finish(id, chunkSize)
    }

    @Test
    fun `архив собирается из чанков, полученных вразнобой и с повторами`() {
        val sender = OutgoingService(properties())
        val receiver = IncomingService(properties())
        val sent = sender.prepare()
        val order = (0 until sent.totalChunks).shuffled()

        val almost = receiver.receive(sender.frames(sent.id, order.dropLast(1)))
        assertEquals(sent.totalChunks - 1, almost.accepted)
        assertEquals(IncomingStatus.RECEIVING, almost.transfers.single().status)
        assertNull(almost.transfers.single().name)
        assertEquals(HttpStatus.CONFLICT, assertFailsWith<ApiException> { receiver.archive(sent.id) }.status)

        val repeat = receiver.receive(sender.frames(sent.id, order.take(5)))
        assertEquals(5, repeat.duplicates)
        assertEquals(0, repeat.accepted)

        val last = receiver.receive(sender.frames(sent.id, order.takeLast(1))).transfers.single()
        assertEquals(IncomingStatus.READY, last.status)
        assertEquals("проект.zip", last.name)
        assertEquals(sent.sha256, last.sha256)

        val unpacked = buildMap {
            ZipInputStream(receiver.archive(sent.id).second.readBytes().inputStream()).use { zip ->
                generateSequence { zip.nextEntry }.forEach { put(it.name, zip.readBytes()) }
            }
        }
        assertEquals(files.keys, unpacked.keys)
        files.forEach { (path, content) -> assertContentEquals(content, unpacked[path]) }

        assertEquals(1, receiver.receive(sender.frames(sent.id, listOf(0))).duplicates, "готовая передача не портится")
    }

    @Test
    fun `готовый архив передаётся байт в байт и со своим именем`() {
        val sender = OutgoingService(properties())
        val receiver = IncomingService(properties())
        val archive = Random.nextBytes(12_345)
        val id = sender.create("исходники.tar.gz")
        sender.uploadArchive(id, archive.inputStream())
        assertFailsWith<ApiException> { sender.addFile(id, "a", "x".byteInputStream()) }
        val sent = sender.finish(id, 700)
        receiver.receive(sender.frames(id, (0 until sent.totalChunks).shuffled()))

        val (info, file) = receiver.archive(id)
        assertEquals("исходники.tar.gz", info.name)
        assertContentEquals(archive, file.readBytes())
    }

    @Test
    fun `шумовые QR приёмник пропускает`() {
        val sender = OutgoingService(properties())
        val receiver = IncomingService(properties())
        val sent = sender.prepare()
        val order = (0 until sent.totalChunks).flatMap { listOf(it, null, it) }.shuffled()
        val got = receiver.receive(sender.frames(sent.id, order))
        assertEquals(sent.totalChunks, got.accepted)
        assertEquals(sent.totalChunks, got.duplicates)
        assertEquals(sent.totalChunks, got.rejected)
        assertEquals(IncomingStatus.READY, got.transfers.single().status)
    }

    @Test
    fun `один чанк каждый раз кодируется по-новому`() {
        val sender = OutgoingService(properties())
        val id = sender.prepare().id
        val (a, b) = sender.frames(id, listOf(0, 0))
        assertNotEquals(a, b)
        assertContentEquals(FrameCodec.decode(a)!!.payload, FrameCodec.decode(b)!!.payload)
    }

    @Test
    fun `приём продолжается после перезапуска сервера`() {
        val sender = OutgoingService(properties())
        val sent = sender.prepare()
        val frames = sender.frames(sent.id, (0 until sent.totalChunks).toList())
        IncomingService(properties()).receive(frames.take(10))

        val restarted = IncomingService(properties())
        assertEquals(10, restarted.list().single().receivedChunks)
        restarted.receive(frames.drop(10))
        assertEquals(IncomingStatus.READY, restarted.list().single().status)

        val again = IncomingService(properties()).list().single()
        assertEquals(IncomingStatus.READY, again.status)
        assertEquals(sent.totalChunks, again.receivedChunks)
    }

    @Test
    fun `повреждённый архив не считается готовым`() {
        val sender = OutgoingService(properties())
        val receiver = IncomingService(properties())
        val sent = sender.prepare()
        receiver.receive(sender.frames(sent.id, (1 until sent.totalChunks).toList()))
        val forged = Frame(sent.id, 0, sent.totalChunks, sent.chunkSize, Random.nextBytes(sent.chunkSize))
        receiver.receive(listOf(FrameCodec.encode(forged, ByteArray(FrameCodec.SALT_SIZE))))
        assertEquals(IncomingStatus.FAILED, receiver.list().single().status)
    }

    @Test
    fun `удалённую передачу можно принять заново`() {
        val sender = OutgoingService(properties())
        val receiver = IncomingService(properties())
        val sent = sender.prepare()
        val frames = sender.frames(sent.id, (0 until sent.totalChunks).toList())
        receiver.receive(frames)
        receiver.delete(sent.id)
        assertEquals(emptyList(), receiver.list())
        assertFalse(Files.exists(dir.resolve("incoming").resolve(sent.id)))
        assertEquals(IncomingStatus.READY, receiver.receive(frames).transfers.single().status)
    }

    @Test
    fun `мусор и слишком большие передачи отклоняются`() {
        val receiver = IncomingService(properties(maxChunks = 5))
        val huge = FrameCodec.encode(Frame("0".repeat(16), 0, 6, 10, ByteArray(10)), ByteArray(FrameCodec.SALT_SIZE))
        assertEquals(2, receiver.receive(listOf("https://example.com", huge)).rejected)
        assertEquals(emptyList(), receiver.list())
        assertEquals(
            HttpStatus.CONTENT_TOO_LARGE,
            assertFailsWith<ApiException> { OutgoingService(properties(maxChunks = 5)).prepare() }.status,
        )
    }

    @Test
    fun `пути за пределы архива и дубли запрещены`() {
        val sender = OutgoingService(properties())
        val id = sender.create("x")
        for (path in listOf("../a", "/etc/passwd", "a/../../b", "a//b", "..\\a", "")) {
            assertFailsWith<ApiException>(path) { sender.addFile(id, path, "x".byteInputStream()) }
        }
        sender.addFile(id, "a", "x".byteInputStream())
        assertFailsWith<ApiException> { sender.addFile(id, "a", "x".byteInputStream()) }
    }
}
