package ru.pfq.realme.receiver

import org.slf4j.LoggerFactory
import org.springframework.core.io.FileSystemResource
import org.springframework.core.io.Resource
import org.springframework.http.ContentDisposition
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import ru.pfq.realme.archive.Manifest
import ru.pfq.realme.archive.Package
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.stereotype.Service
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import ru.pfq.realme.protocol.Frame
import ru.pfq.realme.protocol.FrameCodec
import java.io.InputStream
import java.io.SequenceInputStream
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.time.Instant
import java.util.BitSet
import java.util.Enumeration
import java.util.Properties
import java.util.concurrent.ConcurrentHashMap
import kotlin.io.path.exists
import kotlin.io.path.inputStream
import kotlin.io.path.isDirectory
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.name
import kotlin.io.path.outputStream
import kotlin.io.path.writeBytes

enum class IncomingStatus {
    /** Получены не все чанки. */
    RECEIVING,

    /** Все чанки получены, архив склеен и проверен. */
    READY,

    /** Все чанки получены, но архив не прошёл проверку. */
    FAILED,
}

data class IncomingInfo(
    val id: String,
    val status: IncomingStatus,
    val receivedChunks: Int,
    val totalChunks: Int,
    val startedAt: Instant,
    /** Имя, размер и SHA-256 известны, когда архив готов. */
    val name: String?,
    val size: Long?,
    val sha256: String?,
)

data class ReceiveRequest(val frames: List<String>)

/** rejected — сколько QR отброшено (шум, посторонние, испорченные); transfers — состояние передач, которых коснулся запрос. */
data class ReceiveResponse(val accepted: Int, val duplicates: Int, val rejected: Int, val transfers: List<IncomingInfo>)

/**
 * Одна передача на диске:
 * ```
 * {id}/transfer.properties   total, chunkSize, startedAt; после склейки ещё name, size, sha256
 * {id}/chunks/{номер}        полученные чанки, после склейки удаляются
 * {id}/archive               готовый архив
 * ```
 */
private class Incoming(val id: String, val dir: Path, private val meta: Properties) {
    private val log = LoggerFactory.getLogger(javaClass)
    private val chunksDir = dir.resolve("chunks")
    private val received = BitSet()
    private var deleted = false
    val total = meta.getProperty("total").toInt()
    val chunkSize = meta.getProperty("chunkSize").toInt()
    val startedAt: Instant = Instant.parse(meta.getProperty("startedAt"))
    val archive: Path = dir.resolve("archive")
    private var status = IncomingStatus.RECEIVING

    init {
        if (meta.containsKey("sha256")) {
            received.set(0, total)
            status = IncomingStatus.READY
            chunksDir.toFile().deleteRecursively()
        } else {
            Files.createDirectories(chunksDir)
            chunksDir.listDirectoryEntries().mapNotNull { it.name.toIntOrNull() }.forEach(received::set)
            if (received.cardinality() == total) assemble()
        }
    }

    /** true, если чанк новый; null, если передачу успели удалить. */
    @Synchronized
    fun accept(frame: Frame): Boolean? {
        if (deleted) return null
        if (received[frame.index]) return false
        // Через временный файл: чанк, недописанный при сбое, не должен считаться полученным.
        val temp = chunksDir.resolve("${frame.index}.tmp")
        temp.writeBytes(frame.payload)
        Files.move(temp, chunksDir.resolve("${frame.index}"), ATOMIC_MOVE)
        received.set(frame.index)
        if (received.cardinality() == total) assemble()
        return true
    }

    private fun assemble() {
        try {
            // Чанки открываются по одному: их могут быть десятки тысяч.
            val chunks = (0 until total).asSequence().map { chunksDir.resolve("$it").inputStream() }.iterator()
            val stream = SequenceInputStream(object : Enumeration<InputStream> {
                override fun hasMoreElements() = chunks.hasNext()
                override fun nextElement() = chunks.next()
            })
            val manifest = stream.buffered().use { Package.read(it, archive) }
            meta["name"] = manifest.name
            meta["size"] = manifest.size.toString()
            meta["sha256"] = manifest.sha256
            save(dir, meta)
            status = IncomingStatus.READY
            chunksDir.toFile().deleteRecursively()
            log.info("Передача {} готова: {}, {} байт", id, manifest.name, manifest.size)
        } catch (e: Exception) {
            status = IncomingStatus.FAILED
            log.error("Передача {}: не удалось собрать архив", id, e)
        }
    }

    @Synchronized
    fun info() = IncomingInfo(
        id, status, received.cardinality(), total, startedAt,
        meta.getProperty("name"), meta.getProperty("size")?.toLong(), meta.getProperty("sha256"),
    )

    @Synchronized
    fun delete() {
        deleted = true
        dir.toFile().deleteRecursively()
    }

    companion object {
        const val META = "transfer.properties"

        fun save(dir: Path, meta: Properties) {
            val temp = dir.resolve("$META.tmp")
            temp.outputStream().use { meta.store(it, null) }
            Files.move(temp, dir.resolve(META), ATOMIC_MOVE, REPLACE_EXISTING)
        }
    }
}

/** Приём: складывает чанки в любом порядке и склеивает архив, когда получены все. */
@Service
class IncomingService(private val properties: RealmeProperties) {
    private val log = LoggerFactory.getLogger(javaClass)
    private val root = Files.createDirectories(properties.dataDir.resolve("incoming"))
    private val transfers = ConcurrentHashMap<String, Incoming>()

    init {
        // Приём переживает перезапуск сервера.
        for (dir in root.listDirectoryEntries().filter { it.isDirectory() && it.resolve(Incoming.META).exists() }) {
            try {
                val meta = Properties().apply { dir.resolve(Incoming.META).inputStream().use(::load) }
                transfers[dir.name] = Incoming(dir.name, dir, meta)
            } catch (e: Exception) {
                log.error("Не удалось прочитать передачу {}", dir, e)
            }
        }
    }

    fun receive(texts: List<String>): ReceiveResponse {
        var accepted = 0
        var duplicates = 0
        var rejected = 0
        val touched = LinkedHashSet<Incoming>()
        for (text in texts) {
            val frame = FrameCodec.decode(text)
            val transfer = frame?.let(::transferFor)
            if (transfer == null) {
                rejected++
                continue
            }
            when (transfer.accept(frame)) {
                true -> accepted++
                false -> duplicates++
                null -> {
                    rejected++
                    continue
                }
            }
            touched += transfer
        }
        return ReceiveResponse(accepted, duplicates, rejected, touched.map { it.info() })
    }

    fun list(): List<IncomingInfo> = transfers.values.map { it.info() }.sortedByDescending { it.startedAt }

    fun archive(id: String): Pair<IncomingInfo, Path> {
        val transfer = transfers[id] ?: throw ApiException(HttpStatus.NOT_FOUND, "Передача не найдена")
        val info = transfer.info()
        if (info.status != IncomingStatus.READY) throw ApiException(HttpStatus.CONFLICT, "Архив ещё не готов")
        return info to transfer.archive
    }

    fun delete(id: String) {
        transfers.computeIfPresent(id) { _, transfer ->
            transfer.delete()
            null
        }
    }

    private fun transferFor(frame: Frame): Incoming? {
        if (frame.total > properties.maxChunks) return null
        val transfer = transfers.computeIfAbsent(frame.transferId) { id ->
            val meta = Properties().apply {
                setProperty("total", frame.total.toString())
                setProperty("chunkSize", frame.chunkSize.toString())
                setProperty("startedAt", Instant.now().toString())
            }
            val dir = Files.createDirectories(root.resolve(id))
            Incoming.save(dir, meta)
            Incoming(id, dir, meta)
        }
        return transfer.takeIf { it.total == frame.total && it.chunkSize == frame.chunkSize }
    }
}

@RestController
@RequestMapping("/api/incoming")
class IncomingController(private val service: IncomingService) {
    @PostMapping("/frames")
    fun receive(@RequestBody body: ReceiveRequest) = service.receive(body.frames)

    @GetMapping
    fun list() = service.list()

    @GetMapping("/{id}/archive")
    fun archive(@PathVariable id: String): ResponseEntity<Resource> {
        val (info, file) = service.archive(id)
        val disposition = ContentDisposition.attachment().filename(info.name!!, Charsets.UTF_8).build()
        return ResponseEntity.ok()
            .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
            .contentType(MediaType.APPLICATION_OCTET_STREAM)
            .body(FileSystemResource(file))
    }

    @DeleteMapping("/{id}")
    fun delete(@PathVariable id: String) = service.delete(id)
}
