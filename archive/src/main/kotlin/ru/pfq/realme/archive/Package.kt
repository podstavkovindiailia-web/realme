package ru.pfq.realme.archive

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.Path
import java.security.DigestOutputStream
import java.security.MessageDigest

/** Сведения об архиве. Идут перед архивом в том же потоке байтов, который режется на чанки. */
class Manifest(val name: String, val size: Long, val sha256: String)

/** Пакет = имя архива, размер, SHA-256 и сам архив. */
object Package {
    fun write(archive: Path, manifest: Manifest, target: Path) {
        DataOutputStream(Files.newOutputStream(target).buffered()).use { out ->
            out.writeUTF(manifest.name)
            out.writeLong(manifest.size)
            out.write(manifest.sha256.hexToByteArray())
            Files.copy(archive, out)
        }
    }

    /** Достаёт архив из пакета. Бросает исключение, если размер или SHA-256 не сошлись. */
    fun read(source: InputStream, archive: Path): Manifest {
        val input = DataInputStream(source)
        val manifest = Manifest(input.readUTF(), input.readLong(), input.readNBytes(32).toHexString())
        val sha = MessageDigest.getInstance("SHA-256")
        val size = DigestOutputStream(Files.newOutputStream(archive), sha).use { input.copyTo(it) }
        check(size == manifest.size) { "Размер архива $size, ожидался ${manifest.size}" }
        check(sha.digest().toHexString() == manifest.sha256) { "SHA-256 архива не совпала" }
        return manifest
    }

    fun sha256(file: Path): String {
        val sha = MessageDigest.getInstance("SHA-256")
        Files.newInputStream(file).use { it.copyTo(DigestOutputStream(OutputStream.nullOutputStream(), sha)) }
        return sha.digest().toHexString()
    }
}
