package ru.pfq.realme.sender

import jakarta.annotation.PreDestroy
import jakarta.servlet.http.HttpServletRequest
import org.springframework.http.HttpStatus
import ru.pfq.realme.archive.Manifest
import ru.pfq.realme.archive.Package
import org.springframework.stereotype.Service
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import ru.pfq.realme.protocol.Frame
import ru.pfq.realme.protocol.FrameCodec
import java.io.InputStream
import java.io.RandomAccessFile
import java.nio.file.Files
import java.nio.file.Path
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

data class CreateOutgoing(val name: String)
data class CreatedOutgoing(val id: String)
data class FinishOutgoing(val chunkSize: Int)

/** null вместо номера чанка — лишний QR с белым шумом. */
data class FramesRequest(val indexes: List<Int?>)

data class FramesResponse(val frames: List<String>)
data class OutgoingInfo(
    val id: String,
    val name: String,
    val size: Long,
    val sha256: String,
    val chunkSize: Int,
    val totalChunks: Int,
)

/**
 * Будущий архив: либо zip, который наполняется файлами из браузера, либо готовый архив пользователя.
 * Файлы сразу сжимаются, на диск по отдельности не пишутся.
 */
private class Draft(val name: String, val dir: Path) {
    val archive: Path = dir.resolve("archive")
    private val zip = ZipOutputStream(Files.newOutputStream(archive).buffered())
    private val paths = HashSet<String>()
    private var broken = false
    private var uploadedName: String? = null
    val archiveName: String get() = uploadedName ?: "$name.zip"

    /** Готовый архив передаётся как есть, без повторного сжатия. */
    @Synchronized
    fun upload(content: InputStream) {
        if (paths.isNotEmpty() || uploadedName != null) {
            throw ApiException(HttpStatus.BAD_REQUEST, "В этой передаче уже есть файлы")
        }
        broken = true
        runCatching { zip.close() }
        val size = Files.newOutputStream(archive).use { content.copyTo(it) }
        if (size == 0L) throw ApiException(HttpStatus.BAD_REQUEST, "Архив пустой")
        uploadedName = name
        broken = false
    }

    @Synchronized
    fun add(rawPath: String, content: InputStream) {
        if (uploadedName != null) throw ApiException(HttpStatus.BAD_REQUEST, "Архив уже загружен")
        val path = cleanPath(rawPath)
        if (!paths.add(path)) throw ApiException(HttpStatus.BAD_REQUEST, "Файл $path уже добавлен")
        broken = true // останется true, если загрузка оборвётся посреди файла
        zip.putNextEntry(ZipEntry(path))
        content.copyTo(zip)
        zip.closeEntry()
        broken = false
    }

    @Synchronized
    fun finish() {
        if (broken) throw ApiException(HttpStatus.CONFLICT, "Загрузка файла оборвалась, начните заново")
        if (uploadedName != null) return
        if (paths.isEmpty()) throw ApiException(HttpStatus.BAD_REQUEST, "Нет файлов для передачи")
        zip.close()
    }

    @Synchronized
    fun discard() {
        runCatching { zip.close() }
        dir.toFile().deleteRecursively()
    }

    private fun cleanPath(raw: String): String {
        val parts = raw.replace('\\', '/').split('/')
        if (parts.any { it.isEmpty() || it == "." || it == ".." || '\u0000' in it }) {
            throw ApiException(HttpStatus.BAD_REQUEST, "Недопустимый путь файла: $raw")
        }
        return parts.joinToString("/")
    }
}

private class Outgoing(val info: OutgoingInfo, val dir: Path, val packageFile: Path)

/** Отправка: сжимает файлы, режет пакет на чанки и отдаёт их как тексты QR. */
@Service
class OutgoingService(private val properties: RealmeProperties) {
    private val root = properties.dataDir.resolve("outgoing")
    private val random = SecureRandom()
    private val drafts = ConcurrentHashMap<String, Draft>()
    private val ready = ConcurrentHashMap<String, Outgoing>()

    init {
        // Отправка живёт, пока работает сервер: остатки прошлого запуска не нужны.
        root.toFile().deleteRecursively()
        Files.createDirectories(root)
    }

    fun create(name: String): String {
        val clean = name.trim().replace(Regex("""[\\/:*?"<>|\p{Cntrl}]"""), "_").take(100).ifEmpty { "archive" }
        val id = FrameCodec.idToHex(randomBytes(8))
        drafts[id] = Draft(clean, Files.createDirectory(root.resolve(id)))
        return id
    }

    fun addFile(id: String, path: String, content: InputStream) = draft(id).add(path, content)

    fun uploadArchive(id: String, content: InputStream) = draft(id).upload(content)

    fun finish(id: String, chunkSize: Int): OutgoingInfo {
        if (chunkSize !in MIN_CHUNK_SIZE..FrameCodec.MAX_CHUNK_SIZE) {
            throw ApiException(
                HttpStatus.BAD_REQUEST,
                "Размер чанка должен быть от $MIN_CHUNK_SIZE до ${FrameCodec.MAX_CHUNK_SIZE} байт",
            )
        }
        val draft = draft(id)
        draft.finish()
        val manifest = Manifest(draft.archiveName, Files.size(draft.archive), Package.sha256(draft.archive))
        val packageFile = draft.dir.resolve("package.bin")
        Package.write(draft.archive, manifest, packageFile)
        Files.delete(draft.archive)

        val total = (Files.size(packageFile) + chunkSize - 1) / chunkSize
        drafts.remove(id)
        if (total > properties.maxChunks) {
            draft.discard()
            throw ApiException(
                HttpStatus.CONTENT_TOO_LARGE,
                "Архив слишком большой: $total чанков при пределе ${properties.maxChunks}",
            )
        }
        val info = OutgoingInfo(id, manifest.name, manifest.size, manifest.sha256, chunkSize, total.toInt())
        ready[id] = Outgoing(info, draft.dir, packageFile)
        return info
    }

    fun info(id: String): OutgoingInfo = outgoing(id).info

    /**
     * Тексты QR для чанков в запрошенном порядке, соль новая при каждом вызове.
     * На месте null — шум: с виду такой же QR, но внутри случайные байты, и приёмник отбросит его по CRC.
     */
    fun frames(id: String, indexes: List<Int?>): List<String> {
        val outgoing = outgoing(id)
        val info = outgoing.info
        if (indexes.size > MAX_FRAMES_PER_REQUEST || indexes.any { it != null && it !in 0 until info.totalChunks }) {
            throw ApiException(HttpStatus.BAD_REQUEST, "Некорректный список чанков")
        }
        return RandomAccessFile(outgoing.packageFile.toFile(), "r").use { file ->
            indexes.map { index ->
                if (index == null) return@map FrameCodec.noise(info.chunkSize, ::randomBytes)
                val offset = index.toLong() * info.chunkSize
                val payload = ByteArray(minOf(info.chunkSize.toLong(), file.length() - offset).toInt())
                file.seek(offset)
                file.readFully(payload)
                FrameCodec.encode(
                    Frame(id, index, info.totalChunks, info.chunkSize, payload),
                    randomBytes(FrameCodec.SALT_SIZE),
                )
            }
        }
    }

    fun delete(id: String) {
        drafts.remove(id)?.discard()
        ready.remove(id)?.dir?.toFile()?.deleteRecursively()
    }

    @PreDestroy
    fun close() {
        drafts.values.forEach { it.discard() }
        root.toFile().deleteRecursively()
    }

    private fun randomBytes(size: Int) = ByteArray(size).also(random::nextBytes)
    private fun draft(id: String) = drafts[id] ?: throw notFound()
    private fun outgoing(id: String) = ready[id] ?: throw notFound()
    private fun notFound() = ApiException(HttpStatus.NOT_FOUND, "Передача не найдена, начните заново")

    private companion object {
        const val MIN_CHUNK_SIZE = 100
        const val MAX_FRAMES_PER_REQUEST = 200
    }
}

@RestController
@RequestMapping("/api/outgoing")
class OutgoingController(private val service: OutgoingService) {
    @PostMapping
    fun create(@RequestBody body: CreateOutgoing) = CreatedOutgoing(service.create(body.name))

    @PostMapping("/{id}/files")
    fun addFile(@PathVariable id: String, @RequestParam path: String, request: HttpServletRequest) =
        service.addFile(id, path, request.inputStream)

    @PostMapping("/{id}/archive")
    fun uploadArchive(@PathVariable id: String, request: HttpServletRequest) =
        service.uploadArchive(id, request.inputStream)

    @PostMapping("/{id}/finish")
    fun finish(@PathVariable id: String, @RequestBody body: FinishOutgoing) = service.finish(id, body.chunkSize)

    @GetMapping("/{id}")
    fun info(@PathVariable id: String) = service.info(id)

    @PostMapping("/{id}/frames")
    fun frames(@PathVariable id: String, @RequestBody body: FramesRequest) =
        FramesResponse(service.frames(id, body.indexes))

    @DeleteMapping("/{id}")
    fun delete(@PathVariable id: String) = service.delete(id)
}
