package app.paperdiary

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import app.paperdiary.ui.binder.BinderScreen
import app.paperdiary.ui.settings.SettingsScreen
import app.paperdiary.ui.shelf.ShelfScreen
import app.paperdiary.ui.theme.PaperTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            PaperTheme {
                // 화면이 셋뿐이라 내비게이션 라이브러리 없이 상태 하나로 바꿔요
                var screen by rememberSaveable { mutableStateOf("shelf") }
                var diaryId by rememberSaveable { mutableStateOf<String?>(null) }
                BackHandler(enabled = screen != "shelf") { screen = "shelf" }
                when (screen) {
                    "binder" -> BinderScreen(diaryId = diaryId!!, onClose = { screen = "shelf" })
                    "settings" -> SettingsScreen(onBack = { screen = "shelf" })
                    else -> ShelfScreen(
                        onOpen = { diaryId = it.id; screen = "binder" },
                        onSettings = { screen = "settings" },
                    )
                }
            }
        }
    }
}
