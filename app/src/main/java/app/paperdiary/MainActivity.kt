package app.paperdiary

import android.os.Bundle
import kotlinx.coroutines.flow.first
import androidx.compose.runtime.collectAsState
import androidx.compose.material3.*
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
                var screen by rememberSaveable { mutableStateOf("startup") }
                var diaryId by rememberSaveable { mutableStateOf<String?>(null) }
                androidx.compose.runtime.LaunchedEffect(Unit) {
                    if (screen == "startup") {
                        val target = runCatching {
                            graph.meta.load()
                            val last = getPreferences(MODE_PRIVATE).getString("lastDiary", null)
                            if (!graph.meta.openToday.value) null else {
                                val diaries = graph.binder.diaries().first()
                                diaries.find { it.id == last } ?: diaries.firstOrNull()
                            }
                        }.getOrNull()
                        diaryId = target?.id
                        screen = if (target == null) "shelf" else "today"
                    }
                }
                val help = graph.meta.showKptHelp
                if (help.collectAsState().value) AlertDialog(
                    onDismissRequest = { help.value = false },
                    title = { Text("KPT 짧게") },
                    text = { Text("K  목표에 도움 된 행동\nP  굳이 안 해도 됐던 일\nT  다음 주 딱 하나") },
                    confirmButton = { TextButton({ help.value = false }) { Text("확인") } }
                )
                BackHandler(enabled = screen != "shelf") { screen = "shelf" }
                when (screen) {
                    "startup" -> Unit
                    "today" -> BinderScreen(diaryId!!, { screen = "shelf" }, openToday = true)
                    "binder" -> BinderScreen(diaryId = diaryId!!, onClose = { screen = "shelf" })
                    "settings" -> SettingsScreen(onBack = { screen = "shelf" })
                    else -> ShelfScreen(
                        onOpen = { getPreferences(MODE_PRIVATE).edit().putString("lastDiary", it.id).apply(); diaryId = it.id; screen = "binder" },
                        onSettings = { screen = "settings" },
                    )
                }
            }
        }
    }
}
