package ru.pfq.realme.receiver

import org.junit.jupiter.api.io.TempDir
import ru.pfq.realme.archive.Manifest
import ru.pfq.realme.archive.Package
import ru.pfq.realme.protocol.Frame
import ru.pfq.realme.protocol.FrameCodec
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.readBytes
import kotlin.io.path.writeBytes
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse

/** Готовый пакет и его кадры для имитации телефона. */
private class Sent(val id: String, val archive: ByteArray, val name: String, val total: Int, val chunkSize: Int, val pkg: ByteArray) {
    fun frame(index: Int): String {
        val offset = index * chunkSize
        val payload = pkg.copyOfRange(offset, minOf(offset + chunkSize, pkg.size))
        return FrameCodec.encode(Frame(id, index, total, chunkSize, payload), Random.nextBytes(FrameCodec.SALT_SIZE))
    }

    fun frames(order: List<Int>) = order.map(::frame)
    fun all() = frames((0 until total).toList())
}

class IncomingTest {
    @TempDir
    lateinit var dir: Path

    private fun properties(maxChunks: Int = 10_000) = RealmeProperties(dir, maxChunks)

    private fun prepare(chunkSize: Int = 500, name: String = "проект.zip", size: Int = 20_000): Sent {
        val archiveBytes = Random.nextBytes(size)
        val archive = dir.resolve("src").also { it.writeBytes(archiveBytes) }
        val pkgPath = dir.resolve("pkg")
        Package.write(archive, Manifest(name, size.toLong(), Package.sha256(archive)), pkgPath)
        val pkg = pkgPath.readBytes()
        val id = FrameCodec.idToHex(Random.nextBytes(8))
        return Sent(id, archiveBytes, name, (pkg.size + chunkSize - 1) / chunkSize, chunkSize, pkg)
    }

    @Test
    fun `архив собирается из кадров вразнобой, с повторами и шумом`() {
        val receiver = IncomingService(properties())
        val sent = prepare()
        val order = (0 until sent.total).flatMap { listOf(it, it) }.shuffled() // каждый дважды
        val withNoise = order.map(sent::frame) + FrameCodec.noise(sent.chunkSize, Random::nextBytes)

        val result = receiver.receive(withNoise)
        assertEquals(sent.total, result.accepted)
        assertEquals(sent.total, result.duplicates)
        assertEquals(1, result.rejected, "шум отброшен")
        val info = result.transfers.single()
        assertEquals(IncomingStatus.READY, info.status)
        assertEquals(sent.name, info.name)

        val (_, file) = receiver.archive(sent.id)
        assertContentEquals(sent.archive, file.readBytes())
    }

    @Test
    fun `повреждённый чанк приводит к FAILED`() {
        val receiver = IncomingService(properties())
        val sent = prepare()
        receiver.receive(sent.frames((1 until sent.total).toList()))
        val forged = Frame(sent.id, 0, sent.total, sent.chunkSize, Random.nextBytes(sent.chunkSize))
        receiver.receive(listOf(FrameCodec.encode(forged, Random.nextBytes(FrameCodec.SALT_SIZE))))
        assertEquals(IncomingStatus.FAILED, receiver.list().single().status)
    }

    @Test
    fun `приём продолжается после перезапуска`() {
        val sent = prepare()
        val frames = sent.all()
        IncomingService(properties()).receive(frames.take(10))
        val restarted = IncomingService(properties())
        assertEquals(10, restarted.list().single().receivedChunks)
        restarted.receive(frames.drop(10))
        assertEquals(IncomingStatus.READY, IncomingService(properties()).list().single().status)
    }

    @Test
    fun `удалённую передачу можно принять заново`() {
        val receiver = IncomingService(properties())
        val sent = prepare()
        receiver.receive(sent.all())
        receiver.delete(sent.id)
        assertEquals(emptyList(), receiver.list())
        assertFalse(Files.exists(dir.resolve("incoming").resolve(sent.id)))
        assertEquals(IncomingStatus.READY, receiver.receive(sent.all()).transfers.single().status)
    }

    @Test
    fun `мусор и слишком большие передачи отклоняются`() {
        val receiver = IncomingService(properties(maxChunks = 5))
        val huge = FrameCodec.encode(Frame("0".repeat(16), 0, 6, 10, ByteArray(10)), Random.nextBytes(FrameCodec.SALT_SIZE))
        assertEquals(2, receiver.receive(listOf("https://example.com", huge)).rejected)
        assertEquals(emptyList(), receiver.list())
    }
}
