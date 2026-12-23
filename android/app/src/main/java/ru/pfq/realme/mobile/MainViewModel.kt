package ru.pfq.realme.mobile

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.IOException

data class UiState(
    val serverUrl: String = "",
    val urlValid: Boolean = false,
    val progress: ScanProgress? = null,
    val pending: Int = 0,
    /** Последний ответ сервера о текущей передаче. */
    val server: TransferStatus? = null,
    val error: String? = null,
)

class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val prefs = app.getSharedPreferences("realme", Context.MODE_PRIVATE)
    private val session = ScanSession()
    private val client = ServerClient()
    private val _state = MutableStateFlow(UiState())
    val state = _state.asStateFlow()

    init {
        setServerUrl(prefs.getString(KEY_URL, "").orEmpty())
        viewModelScope.launch(Dispatchers.IO) {
            while (isActive) {
                if (!sendPending()) delay(300)
            }
        }
    }

    fun setServerUrl(url: String) {
        prefs.edit().putString(KEY_URL, url).apply()
        _state.update { it.copy(serverUrl = url, urlValid = ServerClient.parseUrl(url) != null, error = null) }
    }

    fun onScan(text: String) {
        session.onScan(text)
        publish()
    }

    /** Забыть отсканированное, чтобы принять ту же передачу заново, например после удаления на сервере. */
    fun reset() {
        session.reset()
        _state.update { it.copy(progress = null, pending = 0, server = null, error = null) }
    }

    /** true, если что-то отправлено. */
    private suspend fun sendPending(): Boolean {
        val url = ServerClient.parseUrl(_state.value.serverUrl) ?: return false
        val batch = session.peek(BATCH)
        if (batch.isEmpty()) return false
        try {
            val transfers = client.send(url, batch)
            session.confirm(batch)
            _state.update { it.copy(server = transfers.lastOrNull() ?: it.server, error = null) }
            publish()
            return true
        } catch (e: IOException) {
            _state.update { it.copy(error = e.message ?: "Нет связи с сервером") }
            delay(1500)
            return false
        }
    }

    private fun publish() = _state.update { it.copy(progress = session.progress, pending = session.pendingCount) }

    private companion object {
        const val KEY_URL = "serverUrl"
        const val BATCH = 50
    }
}
