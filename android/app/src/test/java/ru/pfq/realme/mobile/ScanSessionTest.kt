package ru.pfq.realme.mobile

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.pfq.realme.protocol.Frame
import ru.pfq.realme.protocol.FrameCodec
import kotlin.random.Random

class ScanSessionTest {
    private val session = ScanSession()
    private fun qr(index: Int, total: Int = 3) =
        FrameCodec.encode(Frame("0123456789abcdef", index, total, 100, ByteArray(100)), Random.nextBytes(8))

    @Test
    fun `повтор чанка с другой солью не отправляется`() {
        assertTrue(session.onScan(qr(1)))
        assertFalse(session.onScan(qr(1)))
        assertTrue(session.onScan(qr(0)))
        assertEquals(ScanProgress("0123456789abcdef", 2, 3), session.progress)
        assertEquals(2, session.pendingCount)
    }

    @Test
    fun `посторонний QR не меняет состояние`() {
        assertFalse(session.onScan("https://example.com"))
        assertNull(session.progress)
    }

    @Test
    fun `чанки ждут в очереди, пока сервер их не примет`() {
        session.onScan(qr(0))
        session.onScan(qr(1))
        val batch = session.peek(50)
        session.onScan(qr(2))
        assertEquals(batch, session.peek(2))
        session.confirm(batch)
        assertEquals(1, session.pendingCount)
    }

    @Test
    fun `подтверждение после сброса не трогает новую очередь`() {
        session.onScan(qr(0))
        val batch = session.peek(50)
        session.reset()
        assertTrue(session.onScan(qr(0)))
        session.confirm(batch)
        assertEquals(1, session.pendingCount)
    }
}
