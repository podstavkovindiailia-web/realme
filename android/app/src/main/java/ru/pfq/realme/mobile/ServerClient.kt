package ru.pfq.realme.mobile

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

@Serializable
data class ReceiveRequest(val frames: List<String>)

@Serializable
data class ReceiveResponse(val transfers: List<TransferStatus>)

@Serializable
data class TransferStatus(
    val id: String,
    val status: String,
    val receivedChunks: Int,
    val totalChunks: Int,
    val name: String? = null,
) {
    val isReady get() = status == "READY"
    val isFailed get() = status == "FAILED"
}

class ServerClient {
    private val json = Json { ignoreUnknownKeys = true }
    private val http = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    /** Отправляет тексты QR как есть. Бросает IOException, если сервер их не принял. */
    fun send(server: HttpUrl, frames: List<String>): List<TransferStatus> {
        val request = Request.Builder()
            .url(server.newBuilder().addPathSegments("api/incoming/frames").build())
            .post(json.encodeToString(ReceiveRequest(frames)).toRequestBody("application/json".toMediaType()))
            .build()
        return http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("Сервер ответил ошибкой ${response.code}")
            try {
                json.decodeFromString<ReceiveResponse>(response.body!!.string()).transfers
            } catch (e: IllegalArgumentException) {
                throw IOException("По этому адресу отвечает не сервер Realme", e)
            }
        }
    }

    companion object {
        /** Понимает и «192.168.1.5:8080» без http://. null, если адрес некорректен. */
        fun parseUrl(text: String): HttpUrl? {
            val trimmed = text.trim()
            if (trimmed.isEmpty()) return null
            return (if ("://" in trimmed) trimmed else "http://$trimmed").toHttpUrlOrNull()
        }
    }
}
