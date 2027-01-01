package app.paperdiary.ui.settings

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.paperdiary.core.backup.Check
import app.paperdiary.core.backup.Manifest
import app.paperdiary.data.backup.Sink
import app.paperdiary.graph
import com.jakewharton.processphoenix.ProcessPhoenix
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val g = ctx.graph
    val scope = rememberCoroutineScope()
    var withMedia by remember { mutableStateOf(g.backup.prefs.withMediaDefault) }
    var status by remember { mutableStateOf<String?>(null) }
    var confirm by remember { mutableStateOf<Manifest?>(null) }
    var autos by remember { mutableStateOf(g.backup.autoBackups()) }
    val trashed by g.binder.trashed().collectAsState(emptyList())
    val monthBars by g.meta.monthBars.collectAsState()
    val openToday by g.meta.openToday.collectAsState()
    val retroStyle by g.meta.retroStyle.collectAsState()

    fun inspectThen(uri: Uri) = scope.launch {
        status = "백업 파일을 확인하는 중…"
        when (val c = g.backup.inspect(uri)) {
            is Check.Ok -> { status = null; confirm = c.manifest }
            is Check.Bad -> status = c.why
        }
    }

    val exportTo = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        scope.launch {
            status = "내보내는 중…"
            status = g.backup.export(Sink.ToUri(uri), withMedia).fold({ "백업 파일을 만들었어요" }, { "백업하지 못했어요: ${it.message}" })
        }
    }
    val importFrom = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(::inspectThen) }

    Scaffold(topBar = {
        TopAppBar(title = { Text("설정 · 백업") }, navigationIcon = { IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "뒤로") } })
    }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("백업", style = MaterialTheme.typography.titleMedium)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("사진·내 스티커 함께 담기", Modifier.weight(1f))
                Switch(withMedia, { withMedia = it; g.backup.prefs.withMediaDefault = it })
            }
            Text("끄면 파일이 작아져요. 속지 배경은 늘 담아요.", style = MaterialTheme.typography.bodySmall)
            Button({ exportTo.launch("diary-${LocalDate.now()}.pdiary") }) { Text("파일로 내보내기 (내 파일 · 구글 드라이브)") }
            OutlinedButton({ importFrom.launch(arrayOf("*/*")) }) { Text("백업 파일에서 복원") }
            g.backup.latestBeforeRestore()?.let { f ->
                OutlinedButton({ inspectThen(Uri.fromFile(f)) }) { Text("복원 전으로 되돌리기") }
            }
            status?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
            Text(ctx.getString(app.paperdiary.R.string.restore_note), style = MaterialTheme.typography.bodySmall)

            HorizontalDivider()
            Text("앱 안 자동 백업 (하루 한 번, 최근 3개)", style = MaterialTheme.typography.titleMedium)
            if (autos.isEmpty()) Text("아직 없어요. 충전 중일 때 하루 한 번 만들어요.", style = MaterialTheme.typography.bodySmall)
            autos.forEach { f ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(f.name, Modifier.weight(1f))
                    TextButton({ inspectThen(Uri.fromFile(f)) }) { Text("복원") }
                }
            }
            TextButton({ scope.launch { status = "자동 백업 만드는 중…"; g.backup.autoBackup(); autos = g.backup.autoBackups(); status = "확인했어요 (바뀐 게 없으면 건너뛰어요)" } }) { Text("지금 자동 백업 한 번 돌리기") }

            HorizontalDivider()
            Text("주간 회고 모양", style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                app.paperdiary.core.weekly.RetroStyle.entries.forEach { s ->
                    if (retroStyle == s) Button({}) { Text(s.label) }
                    else OutlinedButton({ scope.launch { g.meta.setRetroStyle(s) } }) { Text(s.label) }
                }
            }
            Row(Modifier.toggleable(monthBars, role = androidx.compose.ui.semantics.Role.Switch) { checked ->
                scope.launch { g.meta.setMonthBars(checked) }
            }, verticalAlignment = Alignment.CenterVertically) {
                Text("먼슬리 일정 · " + if (monthBars) "가로 바" else "날짜별 표시", Modifier.weight(1f))
                Switch(monthBars, null)
            }
            Text("앱 열 때 오늘 속지로 이동")
            Switch(openToday, { scope.launch { g.meta.setOpenToday(it) } })
            Text("KPT는 회고 칸에 K·P·T 안내선만 그려요. 쓴 글씨는 그대로예요.", style = MaterialTheme.typography.bodySmall)

            HorizontalDivider()
            Text("휴지통 (7일 뒤 지워져요)", style = MaterialTheme.typography.titleMedium)
            if (trashed.isEmpty()) Text("비어 있어요", style = MaterialTheme.typography.bodySmall)
            trashed.forEach { p ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(p.title ?: "속지", Modifier.weight(1f))
                    TextButton({ scope.launch { g.binder.untrash(p.id) } }) { Text("되살리기") }
                }
            }
        }
    }

    confirm?.let { m ->
        val day = Instant.ofEpochMilli(m.createdAt).atZone(ZoneId.systemDefault()).toLocalDate()
        AlertDialog({ confirm = null }, title = { Text("복원할까요?") },
            text = { Text(ctx.getString(app.paperdiary.R.string.restore_confirm, day.toString(), m.counts["diaries"] ?: 0, m.counts["pages"] ?: 0)) },
            confirmButton = {
                TextButton({
                    confirm = null
                    scope.launch {
                        status = "복원하는 중… 끝나면 앱이 다시 시작돼요"
                        runCatching { g.backup.restore(m) }
                            .onSuccess { ProcessPhoenix.triggerRebirth(ctx) }
                            .onFailure {
                                // 바꾸던 중 실패했으면 다시 시작해서 RestoreRecovery가 원래대로 돌려요
                                if (g.backup.prefs.restoreActive) ProcessPhoenix.triggerRebirth(ctx)
                                else status = "복원하지 못했어요. 지금 내용은 그대로예요 (${it.message})"
                            }
                    }
                }) { Text("복원") }
            },
            dismissButton = { TextButton({ confirm = null }) { Text("취소") } })
    }
}
