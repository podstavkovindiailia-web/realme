package ru.pfq.realme.mobile

import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import ru.pfq.realme.protocol.Frame
import ru.pfq.realme.protocol.FrameCodec
import java.io.IOException
import kotlin.random.Random

class ServerClientTest {
    private val client = ServerClient()

    @Test
    fun `адрес можно ввести без схемы`() {
        assertEquals("http://192.168.1.5:8080/", ServerClient.parseUrl(" 192.168.1.5:8080/ ").toString())
        assertEquals("https://realme.lan/", ServerClient.parseUrl("https://realme.lan").toString())
        assertNull(ServerClient.parseUrl(""))
        assertNull(ServerClient.parseUrl("http://"))
    }

    @Test
    fun `отправляет тексты QR и разбирает ответ`() {
        MockWebServer().use { server ->
            server.enqueue(
                MockResponse().setBody(
                    """{"accepted":1,"duplicates":0,"rejected":0,"transfers":[
                       {"id":"ab","status":"READY","receivedChunks":1,"totalChunks":1,"name":"a.zip","size":5}]}""",
                ),
            )
            assertTrue(client.send(server.url("/"), listOf("RLM1:X")).single().isReady)
            val request = server.takeRequest()
            assertEquals("/api/incoming/frames", request.path)
            assertEquals("""{"frames":["RLM1:X"]}""", request.body.readUtf8())
        }
    }

    @Test
    fun `отказ сервера и чужой сайт считаются ошибкой связи`() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(500))
            server.enqueue(MockResponse().setBody("<html>"))
            repeat(2) { assertThrows(IOException::class.java) { client.send(server.url("/"), listOf("x")) } }
        }
    }

    @Test
    fun `настоящий сервер понимает запрос телефона`() {
        val url = System.getProperty("realme.url").orEmpty()
        assumeTrue("REALME_URL не задан", url.isNotEmpty())
        val id = FrameCodec.idToHex(Random.nextBytes(8))
        val qr = FrameCodec.encode(Frame(id, 0, 2, 100, ByteArray(100)), Random.nextBytes(8))
        val status = client.send(ServerClient.parseUrl(url)!!, listOf(qr)).single()
        assertEquals(TransferStatus(id, "RECEIVING", 1, 2), status)
    }
}
