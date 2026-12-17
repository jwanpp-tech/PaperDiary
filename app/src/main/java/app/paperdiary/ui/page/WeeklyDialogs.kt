package app.paperdiary.ui.page

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.paperdiary.core.weekly.WeeklyRules
import app.paperdiary.data.db.HabitEntity
import app.paperdiary.ui.theme.PaperColors
import java.time.LocalDate

/**
 * §6-2 무드 고르기. 판에는 1~5만 있어서 범위 밖 값은 고를 수 없어요 (§6-4 mood.level은 화면이 막아요).
 * 단추는 §3-1 누르는 칸 36dp 이상.
 */
@Composable
fun MoodPicker(date: LocalDate, current: Int?, onPick: (Int) -> Unit, onClear: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(onDismiss,
        title = { Text("${date.monthValue}/${date.dayOfMonth} 무드") },
        text = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                WeeklyRules.MOOD_LEVELS.forEach { lv ->
                    if (lv == current) FilledTonalButton({ onPick(lv) }, Modifier.size(48.dp)) { Text("$lv") }
                    else OutlinedButton({ onPick(lv) }, Modifier.size(48.dp)) { Text("$lv") }
                }
            }
        },
        confirmButton = { TextButton(onDismiss) { Text("닫기") } },
        dismissButton = { if (current != null) TextButton(onClear) { Text("지우기") } },
    )
}

/**
 * §6-2 해빗 고치기 (최대 5줄). 지우기는 없고 숨기기만 있어요 → 지난 주 체크 기록이 남아요.
 */
@Composable
fun HabitsDialog(vm: PageViewModel, onDismiss: () -> Unit) {
    val all by vm.allHabits.collectAsState()
    val active = all.filter { !it.archived }
    val hidden = all.filter { it.archived }
    var newName by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf<HabitEntity?>(null) }

    AlertDialog(onDismiss, title = { Text("해빗") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            active.forEach { h ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(h.name, Modifier.weight(1f))
                    TextButton({ editing = h }) { Text("이름") }
                    TextButton({ vm.archiveHabit(h.id) }) { Text("숨기기") }
                }
            }
            if (active.size < WeeklyRules.MAX_HABITS) Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(newName, { newName = it }, Modifier.weight(1f), singleLine = true, placeholder = { Text("새 해빗") })
                TextButton({ vm.addHabit(newName); newName = "" }, enabled = newName.isNotBlank()) { Text("더하기") }
            } else Text("해빗은 ${WeeklyRules.MAX_HABITS}개까지예요. 하나를 숨기면 더할 수 있어요.", style = MaterialTheme.typography.bodySmall, color = PaperColors.Muted)
            if (hidden.isNotEmpty()) {
                HorizontalDivider()
                Text("숨긴 해빗 (기록은 그대로)", style = MaterialTheme.typography.bodySmall, color = PaperColors.Muted)
                hidden.forEach { h ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(h.name, Modifier.weight(1f), color = PaperColors.Muted)
                        TextButton({ vm.unarchiveHabit(h.id) }, enabled = active.size < WeeklyRules.MAX_HABITS) { Text("다시 보이기") }
                    }
                }
            }
        }
    }, confirmButton = { TextButton(onDismiss) { Text("닫기") } })

    editing?.let { h ->
        var t by remember(h.id) { mutableStateOf(h.name) }
        AlertDialog({ editing = null }, title = { Text("해빗 이름") },
            text = { OutlinedTextField(t, { t = it }, singleLine = true) },
            confirmButton = { TextButton({ vm.renameHabit(h.id, t); editing = null }, enabled = t.isNotBlank()) { Text("바꾸기") } },
            dismissButton = { TextButton({ editing = null }) { Text("취소") } })
    }
}
