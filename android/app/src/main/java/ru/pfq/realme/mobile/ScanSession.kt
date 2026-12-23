package ru.pfq.realme.mobile

import ru.pfq.realme.protocol.FrameCodec
import java.util.BitSet

/** Сколько чанков передачи увидел телефон. */
data class ScanProgress(val transferId: String, val scanned: Int, val total: Int)

/**
 * Отсканированные чанки, которые ещё не принял сервер.
 * Один чанк попадает в очередь один раз, хотя из-за соли его QR при каждом показе другой.
 */
class ScanSession {
    private val scanned = HashMap<String, BitSet>()
    private val pending = ArrayDeque<String>()

    @get:Synchronized
    var progress: ScanProgress? = null
        private set

    @get:Synchronized
    val pendingCount: Int get() = pending.size

    /** true, если это новый чанк. */
    @Synchronized
    fun onScan(text: String): Boolean {
        val frame = FrameCodec.decode(text) ?: return false
        val seen = scanned.getOrPut(frame.transferId) { BitSet() }
        val isNew = !seen[frame.index]
        if (isNew) {
            seen.set(frame.index)
            pending.addLast(text)
        }
        progress = ScanProgress(frame.transferId, seen.cardinality(), frame.total)
        return isNew
    }

    /** Начало очереди. Чанки остаются в ней до [confirm]: если связь оборвётся, они уйдут повторно. */
    @Synchronized
    fun peek(max: Int): List<String> = pending.take(max)

    @Synchronized
    fun confirm(sent: List<String>) {
        // После reset() во время отправки очередь уже другая.
        if (pending.take(sent.size) == sent) repeat(sent.size) { pending.removeFirst() }
    }

    @Synchronized
    fun reset() {
        scanned.clear()
        pending.clear()
        progress = null
    }
}
