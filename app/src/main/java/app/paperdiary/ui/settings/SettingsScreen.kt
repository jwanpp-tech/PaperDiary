package app.paperdiary.ui.settings

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.navigationBarsPadding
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

/** 보일 캘린더 고르기. 끈 캘린더 일정은 위클리 · 먼슬리 · 데일리 어디에도 안 나와요 */
@Composable
private fun CalendarPicker() {
    val g = LocalContext.current.graph
    val hidden by g.calendar.hidden.collectAsState()
    var list by remember { mutableStateOf<List<app.paperdiary.data.calendar.CalInfo>?>(null) }
    androidx.compose.runtime.LaunchedEffect(Unit) { list = g.calendar.calendars() }
    Text("보일 캘린더", style = MaterialTheme.typography.titleMedium)
    val cals = list
    when {
        !g.calendar.hasPermission() -> Text("일정 권한이 없어요. 속지의 일정 칸을 손가락으로 눌러 연결해 주세요.", style = MaterialTheme.typography.bodySmall)
        cals == null -> Text("불러오는 중…", style = MaterialTheme.typography.bodySmall)
        cals.isEmpty() -> Text("이 기기에 캘린더가 없어요", style = MaterialTheme.typography.bodySmall)
        else -> cals.groupBy { it.account }.forEach { (account, items) ->
            // 계정 이름이 캘린더 이름과 같으면(구글 기본 캘린더) 제목은 한 번만
            if (account.isNotBlank() && !(items.size == 1 && items[0].name == account)) Text(account, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            items.forEach { c ->
                val on = c.id !in hidden
                Row(Modifier.toggleable(on, role = androidx.compose.ui.semantics.Role.Switch) { g.calendar.setShown(c.id, it) },
                    verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.foundation.Canvas(Modifier.padding(end = 10.dp).size(12.dp)) { drawCircle(androidx.compose.ui.graphics.Color(c.color)) }
                    Text(c.name, Modifier.weight(1f))
                    Switch(on, null)
                }
            }
        }
    }
}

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
        Column(Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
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
            Row(Modifier.toggleable(monthBars, role = androidx.compose.ui.semantics.Role.Switch) { checked ->
                scope.launch { g.meta.setMonthBars(checked) }
            }, verticalAlignment = Alignment.CenterVertically) {
                Text("먼슬리 일정 · " + if (monthBars) "가로 바" else "날짜별 표시", Modifier.weight(1f))
                Switch(monthBars, null)
            }
            Text("앱 열 때 오늘 속지로 이동")
            Switch(openToday, { scope.launch { g.meta.setOpenToday(it) } })

            HorizontalDivider()
            CalendarPicker()

            HorizontalDivider()
            Text("휴지통 (7일 뒤 지워져요)", style = MaterialTheme.typography.titleMedium)
            var removing by remember { mutableStateOf<List<String>>(emptyList()) }
            if (trashed.isNotEmpty()) TextButton({ removing = trashed.map { it.id } }) { Text("휴지통 비우기") }
            if (removing.isNotEmpty()) AlertDialog({ removing = emptyList() },
                title = { Text("속지 " + removing.size + "장을 완전히 지울까요?") },
                text = { Text("필기와 위젯도 지워져요. 되돌릴 수 없어요.") },
                confirmButton = { TextButton({
                    val ids = removing
                    removing = emptyList()
                    scope.launch { g.binder.erasePages(ids, trashOnly = true) }
                }) { Text("완전히 지우기") } },
                dismissButton = { TextButton({ removing = emptyList() }) { Text("취소") } })
            if (trashed.isEmpty()) Text("비어 있어요", style = MaterialTheme.typography.bodySmall)
            trashed.forEach { p ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(p.title ?: "속지", Modifier.weight(1f))
                    TextButton({ removing = listOf(p.id) }) { Text("지금 지우기") }
                    TextButton({ scope.launch { g.binder.untrash(p.id) } }) { Text("되살리기") }
                }
            }
            // 삼성 고정 작업 표시줄은 내비게이션 인셋으로 안 잡혀서 맨 아래 줄을 가려요
            Spacer(Modifier.height(96.dp))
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
