package ru.pfq.realme.archive

import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.readBytes
import kotlin.io.path.writeBytes
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class PackageTest {
    @TempDir
    lateinit var dir: Path

    @Test
    fun `пакет восстанавливается байт в байт`() {
        val archive = dir.resolve("a.zip").also { it.writeBytes(Random.nextBytes(5000)) }
        val pkg = dir.resolve("pkg.bin")
        Package.write(archive, Manifest("имя.zip", Files.size(archive), Package.sha256(archive)), pkg)

        val out = dir.resolve("out.zip")
        val manifest = Files.newInputStream(pkg).use { Package.read(it, out) }
        assertEquals("имя.zip", manifest.name)
        assertContentEquals(archive.readBytes(), out.readBytes())
    }

    @Test
    fun `повреждённый пакет не проходит проверку`() {
        val archive = dir.resolve("a").also { it.writeBytes(Random.nextBytes(1000)) }
        val pkg = dir.resolve("p")
        Package.write(archive, Manifest("a", 1000, Package.sha256(archive)), pkg)
        val bytes = pkg.readBytes()
        bytes[bytes.size - 1] = (bytes.last() + 1).toByte()
        pkg.writeBytes(bytes)
        assertFailsWith<IllegalStateException> { Files.newInputStream(pkg).use { Package.read(it, dir.resolve("o")) } }
    }
}
