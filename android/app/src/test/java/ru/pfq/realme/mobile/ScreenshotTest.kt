package ru.pfq.realme.mobile

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Снимки экранов: app/build/outputs/roborazzi */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w400dp-h800dp-xhdpi")
class ScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    private val base = UiState(serverUrl = "192.168.1.5:8080", urlValid = true)

    private fun show(name: String, title: String, state: UiState) {
        compose.setContent { MaterialTheme(lightColorScheme()) { ScannerScreen(state, {}, {}) {} } }
        compose.onNodeWithText(title).assertExists()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/$name.png")
    }

    @Test
    fun scanning() = show(
        "scanning",
        "Отсканировано 120 из 300",
        base.copy(
            progress = ScanProgress("a", 120, 300),
            pending = 4,
            server = TransferStatus("a", "RECEIVING", 116, 300),
        ),
    )

    @Test
    fun ready() = show(
        "ready",
        "Готово",
        base.copy(progress = ScanProgress("a", 300, 300), server = TransferStatus("a", "READY", 300, 300, "src.zip")),
    )

    @Test
    fun `готовность прошлой передачи не показывается для новой`() = show(
        "next",
        "Отсканировано 1 из 5",
        base.copy(progress = ScanProgress("b", 1, 5), server = TransferStatus("a", "READY", 300, 300, "src.zip")),
    )
}
