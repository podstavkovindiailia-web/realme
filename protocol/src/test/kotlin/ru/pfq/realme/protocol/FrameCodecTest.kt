package ru.pfq.realme.protocol

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FrameCodecTest {
    private val id = "00ff10a0b0c0d0e0"
    private fun salt() = Random.nextBytes(FrameCodec.SALT_SIZE)

    @Test
    fun `base45 совпадает с примерами из RFC 9285`() {
        assertEquals("BB8", Base45.encode("AB".toByteArray()))
        assertEquals("%69 VD92EX0", Base45.encode("Hello!!".toByteArray()))
        assertEquals("ietf!", Base45.decode("QED8WEX0")!!.decodeToString())
        assertNull(Base45.decode("GGW2"))
        assertNull(Base45.decode(":::"))
        assertNull(Base45.decode("bb8"))
    }

    @Test
    fun `кадр восстанавливается при любой длине данных`() {
        for (size in listOf(1, 2, 31, 32, 33, 600, 1999, 2000)) {
            val payload = Random.nextBytes(size)
            val frame = assertNotNull(FrameCodec.decode(FrameCodec.encode(Frame(id, 6, 7, 2000, payload), salt())))
            assertEquals(id, frame.transferId)
            assertEquals(6, frame.index)
            assertEquals(7, frame.total)
            assertEquals(2000, frame.chunkSize)
            assertContentEquals(payload, frame.payload)
        }
    }

    @Test
    fun `с другой солью меняется весь код, а не только его начало`() {
        val frame = Frame(id, 0, 2, 600, ByteArray(600))
        val a = FrameCodec.encode(frame, salt())
        val b = FrameCodec.encode(frame, salt())
        assertNotEquals(a, b)
        val same = a.indices.count { a[it] == b[it] }
        assertTrue(same < a.length / 10, "Совпало $same символов из ${a.length}")
    }

    @Test
    fun `текст состоит из символов алфавитно-цифрового режима QR`() {
        val text = FrameCodec.encode(Frame(id, 0, 1, 600, Random.nextBytes(600)), salt())
        assertTrue(text.all { it in "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ $%*+-./:" })
    }

    @Test
    fun `шум выглядит как чанк, но не распознаётся`() {
        val real = FrameCodec.encode(Frame(id, 0, 2, 600, Random.nextBytes(600)), salt())
        repeat(1000) {
            val noise = FrameCodec.noise(600, Random::nextBytes)
            assertEquals(real.length, noise.length)
            assertNull(FrameCodec.decode(noise))
        }
    }

    @Test
    fun `посторонние и испорченные коды отбрасываются`() {
        assertNull(FrameCodec.decode("https://example.com"))
        assertNull(FrameCodec.decode("RLM1:"))
        val text = FrameCodec.encode(Frame(id, 0, 1, 100, Random.nextBytes(50)), salt())
        assertNull(FrameCodec.decode(text.dropLast(3)))
        for (i in FrameCodec.PREFIX.length until text.length) {
            val broken = text.replaceRange(i, i + 1, if (text[i] == '0') "1" else "0")
            assertNull(FrameCodec.decode(broken), "Ошибка в символе $i не замечена")
        }
    }
}
