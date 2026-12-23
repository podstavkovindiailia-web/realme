package ru.pfq.realme.mobile

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp

private val Ready = Color(0xFF14713D)

@Composable
fun ScannerScreen(
    state: UiState,
    onUrlChange: (String) -> Unit,
    onReset: () -> Unit,
    camera: @Composable (Modifier) -> Unit,
) {
    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().safeDrawingPadding()) {
            OutlinedTextField(
                value = state.serverUrl,
                onValueChange = onUrlChange,
                label = { Text("Адрес сервера") },
                placeholder = { Text("192.168.1.5:8080") },
                isError = state.serverUrl.isNotBlank() && !state.urlValid,
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                modifier = Modifier.fillMaxWidth().padding(16.dp),
            )
            Box(Modifier.weight(1f).fillMaxWidth().background(Color.Black)) { camera(Modifier.fillMaxSize()) }
            Status(state, onReset)
        }
    }
}

@Composable
private fun Status(state: UiState, onReset: () -> Unit) {
    val progress = state.progress
    // Ответ сервера мог относиться к предыдущей передаче.
    val server = state.server?.takeIf { it.id == progress?.transferId }
    val ready = server?.isReady == true
    Column(
        Modifier.fillMaxWidth().background(if (ready) Ready else Color.Transparent).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        val textColor = if (ready) Color.White else MaterialTheme.colorScheme.onSurface
        val title = when {
            ready -> "Готово"
            server?.isFailed == true -> "Архив повреждён"
            progress == null -> "Наведите камеру на QR"
            progress.scanned == progress.total -> "Все чанки отсканированы, отправляю"
            else -> "Отсканировано ${progress.scanned} из ${progress.total}"
        }
        Text(title, color = textColor, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        when {
            ready -> Text("Сервер собрал ${server?.name}. Показ QR можно остановить.", color = textColor)
            server?.isFailed == true -> Text("Удалите передачу на сервере, нажмите «Сбросить» и отсканируйте заново.")
            progress != null -> {
                LinearProgressIndicator(
                    progress = { progress.scanned.toFloat() / progress.total },
                    modifier = Modifier.fillMaxWidth(),
                )
                Text("На сервере: ${server?.receivedChunks ?: 0}, ждут отправки: ${state.pending}")
            }
        }
        if (!state.urlValid) {
            Text("Укажите адрес сервера, иначе чанки останутся на телефоне", color = MaterialTheme.colorScheme.error)
        } else if (state.error != null) {
            Text("${state.error}. Повторяю отправку.", color = MaterialTheme.colorScheme.error)
        }
        if (progress != null) {
            TextButton(onClick = onReset) { Text("Сбросить", color = if (ready) Color.White else Color.Unspecified) }
        }
    }
}
