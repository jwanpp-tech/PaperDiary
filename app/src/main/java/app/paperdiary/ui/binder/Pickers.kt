package app.paperdiary.ui.binder

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.paperdiary.core.binder.Leaf
import app.paperdiary.core.binder.PageKind
import app.paperdiary.data.TemplateChoice
import app.paperdiary.graph
import app.paperdiary.ui.page.drawPaper
import app.paperdiary.ui.theme.PaperColors
import kotlinx.coroutines.launch

/** ⑭-3 2단계: 템플릿 고르기 (최근 · 기본 · 내 템플릿 + 그림/PDF 가져오기) */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TemplatePicker(onPick: (TemplateChoice) -> Unit, onDismiss: () -> Unit) {
    val g = LocalContext.current.graph
    val mine by g.templates.mine().collectAsState(emptyList())
    var tab by remember { mutableIntStateOf(1) }
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        uri?.let { scope.launch { busy = true; runCatching { g.templates.importImage(it, "내 그림", fill = false) }; busy = false; tab = 2 } }
    }
    val pickPdf = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        uri?.let { scope.launch { busy = true; runCatching { g.templates.importPdf(it, "PDF") }; busy = false; tab = 2 } }
    }
    ModalBottomSheet(onDismiss) {
        TabRow(tab) {
            listOf("최근", "기본", "내 템플릿").forEachIndexed { i, t -> Tab(tab == i, { tab = i }, text = { Text(t) }) }
        }
        val list = when (tab) {
            0 -> mine.take(6)          // 최근 쓴 내 템플릿 (기본 템플릿은 늘 '기본' 탭에)
            1 -> g.templates.builtins.sortedBy { if (it.name in setOf("먼슬리", "체크리스트", "위클리 올인원")) 0 else 1 }
            else -> mine
        }
        if (tab == 2) Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton({ pickImage.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }, enabled = !busy) { Text("그림 가져오기") }
            OutlinedButton({ pickPdf.launch(arrayOf("application/pdf")) }, enabled = !busy) { Text("PDF 가져오기") }
            if (busy) Text("가져오는 중…", Modifier.align(Alignment.CenterVertically))
        }
        LazyVerticalGrid(GridCells.Adaptive(110.dp), Modifier.heightIn(max = 480.dp).padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            items(list, key = { it.ref }) { t ->
                Column(Modifier.clickable { onPick(t) }, horizontalAlignment = Alignment.CenterHorizontally) {
                    Canvas(Modifier.fillMaxWidth().aspectRatio(148f / 210f).border(1.dp, PaperColors.Line).background(PaperColors.Paper)) {
                        drawPaper(t.background, t.art, size.width / 148f, null)   // 미리보기 썸네일
                    }
                    Text(t.name, maxLines = 2)
                }
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

/** ⑭-3′ 3단계: 넣을 자리 */
@Composable
fun WherePicker(onPick: (Where) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(onDismiss, title = { Text("어디에 넣을까요?") }, text = {
        Column {
            listOf(
                Where.AFTER_CURRENT to "지금 속지 뒤", Where.MONTH_END to "이 달 끝", Where.FROM_TOC to "목차에서 고르기",
                Where.HEAD to "다이어리 맨 앞", Where.TAIL to "다이어리 맨 뒤",
            ).forEach { (w, label) -> TextButton({ onPick(w) }, Modifier.fillMaxWidth()) { Text(label) } }
        }
    }, confirmButton = { TextButton(onDismiss) { Text("취소") } })
}

/**
 * ⑭-3′ 목차: 월별 전체 목록 + 검색, 고른 속지에 [앞에] [뒤에].
 * 날짜 속지는 기준으로만 골라요 (날짜 속지 자체는 옮기지 않아요).
 */
@Composable
fun TocPicker(spine: List<Leaf>, exclude: String?, onPick: (index: Int, before: Boolean, list: List<Leaf>) -> Unit, onDismiss: () -> Unit) {
    val list = remember(spine, exclude) { spine.filter { it.key != exclude } }
    var q by remember { mutableStateOf("") }
    var sel by remember { mutableStateOf<Int?>(null) }
    Dialog(onDismiss, DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.fillMaxSize().background(PaperColors.Paper).padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("목차에서 고르기", Modifier.weight(1f))
                TextButton(onDismiss) { Text("닫기") }
            }
            OutlinedTextField(q, { q = it }, Modifier.fillMaxWidth(), placeholder = { Text("검색 (제목·날짜)") }, singleLine = true)
            LazyColumn(Modifier.weight(1f)) {
                itemsIndexed(list) { i, leaf ->
                    if (q.isNotBlank() && !leaf.label.contains(q) && !leaf.key.contains(q)) return@itemsIndexed
                    if (sel == i) HorizontalDivider(thickness = 2.dp, color = PaperColors.Accent)   // 넣을 곳 미리보기
                    Row(
                        Modifier.fillMaxWidth().clickable { sel = i }.padding(vertical = 8.dp, horizontal = if (leaf.kind == PageKind.DIVIDER) 0.dp else 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(if (leaf.kind == PageKind.FREE) "📄 ${leaf.label}" else leaf.label, Modifier.weight(1f))
                        if (sel == i) {
                            TextButton({ onPick(i, true, list) }) { Text("앞에") }
                            TextButton({ onPick(i, false, list) }) { Text("뒤에") }
                        }
                    }
                }
                item {
                    Box(Modifier.fillMaxWidth().padding(8.dp)) {
                        Row(Modifier.align(Alignment.Center)) {
                            TextButton({ onPick(0, true, list) }) { Text("맨 앞에") }
                            Spacer(Modifier.width(16.dp))
                            TextButton({ onPick(list.lastIndex, false, list) }) { Text("맨 뒤에") }
                        }
                    }
                }
            }
        }
    }
}
