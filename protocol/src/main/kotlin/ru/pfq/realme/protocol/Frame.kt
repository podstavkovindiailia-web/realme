package ru.pfq.realme.protocol

import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.zip.CRC32

/** Один чанк передачи. Номера чанков начинаются с нуля. */
class Frame(
    /** Идентификатор передачи: 16 шестнадцатеричных символов. */
    val transferId: String,
    val index: Int,
    val total: Int,
    /** Размер полного чанка в байтах; последний чанк может быть короче. */
    val chunkSize: Int,
    val payload: ByteArray,
)

/**
 * Перевод чанка в текст QR и обратно.
 *
 * ```
 * "RLM1:" + Base45( соль[8] | маска( id[8] | index[4] | total[4] | chunkSize[2] | crc32[4] | данные ) )
 * ```
 *
 * Соль случайна при каждом показе и порождает маску (SHA-256 от соли и счётчика), которая складывается
 * по XOR со всем остальным. Поэтому один и тот же чанк каждый раз выглядит как совсем другой QR:
 * если конкретный рисунок камера читает плохо, на следующем круге он будет другим.
 * Соль едет в самом QR открыто, поэтому это не шифрование.
 */
object FrameCodec {
    const val PREFIX = "RLM1:"
    const val SALT_SIZE = 8
    const val MAX_CHUNK_SIZE = 2000

    private const val ID_SIZE = 8
    private const val HEADER_SIZE = ID_SIZE + 4 + 4 + 2 + 4
    private const val HEX = "0123456789abcdef"

    fun encode(frame: Frame, salt: ByteArray): String {
        require(salt.size == SALT_SIZE) { "Соль должна занимать $SALT_SIZE байт" }
        require(isValid(frame)) { "Некорректный чанк ${frame.index} из ${frame.total}" }
        val id = idToBytes(frame.transferId)
        val body = ByteBuffer.allocate(HEADER_SIZE + frame.payload.size)
            .put(id)
            .putInt(frame.index)
            .putInt(frame.total)
            .putShort(frame.chunkSize.toShort())
            .putInt(checksum(id, frame.index, frame.total, frame.chunkSize, frame.payload))
            .put(frame.payload)
            .array()
        applyMask(body, salt)
        return PREFIX + Base45.encode(salt + body)
    }

    /** Код из случайных байтов: снаружи не отличается от полного чанка, но [decode] вернёт для него null. */
    fun noise(chunkSize: Int, randomBytes: (Int) -> ByteArray): String =
        PREFIX + Base45.encode(randomBytes(SALT_SIZE + HEADER_SIZE + chunkSize))

    /** null, если это шум, посторонний QR или код прочитан с ошибкой. */
    fun decode(text: String): Frame? {
        if (!text.startsWith(PREFIX)) return null
        val bytes = Base45.decode(text.substring(PREFIX.length)) ?: return null
        if (bytes.size <= SALT_SIZE + HEADER_SIZE) return null
        val salt = bytes.copyOfRange(0, SALT_SIZE)
        val body = bytes.copyOfRange(SALT_SIZE, bytes.size)
        applyMask(body, salt)

        val buffer = ByteBuffer.wrap(body)
        val id = ByteArray(ID_SIZE).also { buffer.get(it) }
        val index = buffer.getInt()
        val total = buffer.getInt()
        val chunkSize = buffer.getShort().toInt() and 0xFFFF
        val crc = buffer.getInt()
        val payload = ByteArray(buffer.remaining()).also { buffer.get(it) }
        if (crc != checksum(id, index, total, chunkSize, payload)) return null
        return Frame(idToHex(id), index, total, chunkSize, payload).takeIf(::isValid)
    }

    private fun isValid(frame: Frame): Boolean =
        frame.total > 0 &&
            frame.index in 0 until frame.total &&
            frame.chunkSize in 1..MAX_CHUNK_SIZE &&
            if (frame.index == frame.total - 1) frame.payload.size in 1..frame.chunkSize
            else frame.payload.size == frame.chunkSize

    private fun checksum(id: ByteArray, index: Int, total: Int, chunkSize: Int, payload: ByteArray): Int {
        val header = ByteBuffer.allocate(HEADER_SIZE - 4)
            .put(id).putInt(index).putInt(total).putShort(chunkSize.toShort()).array()
        return CRC32().apply {
            update(header)
            update(payload)
        }.value.toInt()
    }

    private fun applyMask(data: ByteArray, salt: ByteArray) {
        val sha = MessageDigest.getInstance("SHA-256")
        var offset = 0
        var counter = 0
        while (offset < data.size) {
            sha.update(salt)
            sha.update(ByteBuffer.allocate(4).putInt(counter++).array())
            for (b in sha.digest()) {
                if (offset == data.size) break
                data[offset] = (data[offset].toInt() xor b.toInt()).toByte()
                offset++
            }
        }
    }

    fun idToHex(id: ByteArray): String = buildString {
        for (b in id) append(HEX[(b.toInt() shr 4) and 0xF]).append(HEX[b.toInt() and 0xF])
    }

    private fun idToBytes(hex: String): ByteArray {
        require(hex.length == ID_SIZE * 2 && hex.all { it in HEX }) { "Некорректный идентификатор передачи" }
        return ByteArray(ID_SIZE) { (HEX.indexOf(hex[it * 2]) * 16 + HEX.indexOf(hex[it * 2 + 1])).toByte() }
    }
}
