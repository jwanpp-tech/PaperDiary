package app.paperdiary.ui.shelf

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.paperdiary.data.db.COVERS
import app.paperdiary.data.db.DiaryEntity
import app.paperdiary.graph
import app.paperdiary.ui.theme.PaperColors
import app.paperdiary.ui.theme.PaperShapes
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun ShelfScreen(onOpen: (DiaryEntity) -> Unit, onSettings: () -> Unit) {
    val g = LocalContext.current.graph
    val diaries by g.binder.diaries().collectAsState(emptyList())
    var selected by remember { mutableStateOf<DiaryEntity?>(null) }
    var action by remember { mutableStateOf("") }
    var newOpen by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    Scaffold(
        topBar = {
            TopAppBar(title = { Text("책장", style = MaterialTheme.typography.titleLarge) },
                colors = androidx.compose.material3.TopAppBarDefaults.topAppBarColors(containerColor = PaperColors.Desk), actions = {
                IconButton(onClick = onSettings) { Icon(Icons.Default.Settings, "설정·백업") }
            })
        },
        containerColor = PaperColors.Desk,
    ) { pad ->
        LazyVerticalGrid(
            GridCells.Adaptive(140.dp), Modifier.padding(pad).fillMaxSize(),
            contentPadding = PaddingValues(24.dp),
            horizontalArrangement = Arrangement.spacedBy(20.dp), verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            items(diaries, key = { it.id }) { d -> CoverCard(d, Modifier.combinedClickable(onClick = { onOpen(d) }, onLongClick = { selected = d; action = "menu" })) }
            item { NewDiaryCard { newOpen = true } }
        }
    }
    selected?.let { d ->
        var name by remember(d.id) { mutableStateOf(d.name) }
        var count by remember(d.id) { mutableStateOf<Int?>(null) }
        androidx.compose.runtime.LaunchedEffect(d.id) { count = g.binder.count(d.id) }
        AlertDialog({ selected = null }, title = { Text(when (action) {
            "rename" -> "이름 바꾸기"
            "delete" -> "다이어리를 지울까요?"
            else -> d.name
        }) }, text = {
            when (action) {
                "rename" -> OutlinedTextField(name, { name = it }, singleLine = true)
                "delete" -> Text(d.name + " · 휴지통 포함 속지 " + (count?.toString() ?: "…") + "장과 필기, 위젯을 지워요. 되돌릴 수 없어요. 날짜별 공유 기록은 남아요.")
                else -> Column {
                    TextButton({ action = "rename" }) { Text("이름 바꾸기") }
                    TextButton({ action = "delete" }) { Text("지우기") }
                }
            }
        }, confirmButton = {
            if (action == "rename") TextButton({
                selected = null
                scope.launch { g.binder.nameBook(d.id, name) }
            }, enabled = name.isNotBlank()) { Text("저장") }
            if (action == "delete") TextButton({
                selected = null
                scope.launch { g.binder.deleteBook(d.id) }
            }, enabled = count != null) { Text("완전히 지우기") }
        }, dismissButton = { TextButton({ selected = null }) { Text("취소") } })
    }
    if (newOpen) NewDiaryDialog(
        onDone = { name, cover ->
            newOpen = false
            scope.launch { onOpen(g.binder.createDiary(name, cover)) }
        },
        onDismiss = { newOpen = false },
    )
}

/** 표지: 바탕색 + 얇은 테두리 + 사용자가 고른 라벨색 (DESIGN.md §1: 그림자·장식 없이) */
@Composable
fun CoverCard(d: DiaryEntity, modifier: Modifier = Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.fillMaxWidth().aspectRatio(148f / 210f)) {
            Canvas(Modifier.fillMaxSize()) {
                val w = size.width; val h = size.height
                drawRoundRect(PaperColors.Paper, Offset.Zero, Size(w, h), CornerRadius(12.dp.toPx()))
                drawRoundRect(PaperColors.Line, Offset.Zero, Size(w, h), CornerRadius(12.dp.toPx()), style = Stroke(1.dp.toPx()))
                drawLine(PaperColors.Line, Offset(w * 0.1f, 0f), Offset(w * 0.1f, h), 1.dp.toPx())
                for (k in 0..2) drawCircle(PaperColors.Muted, w * 0.03f, Offset(w * 0.05f, h * (0.25f + k * 0.25f)), style = Stroke(1.5.dp.toPx()))
                val label = Color(COVERS[d.cover.coerceIn(COVERS.indices)].toInt())
                drawRoundRect(label, Offset(w * 0.25f, h * 0.3f), Size(w * 0.55f, h * 0.18f), CornerRadius(8.dp.toPx()))
            }
            Text(
                d.name, Modifier.align(Alignment.Center).padding(start = 24.dp, end = 12.dp, bottom = 40.dp),
                style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center, color = PaperColors.Ink, maxLines = 2,
            )
        }
        Spacer(Modifier.height(6.dp))
        // 예전 기간 다이어리만 기간을 보여 줘요
        if (d.months > 0) Text("${d.startMonth} · ${d.months}개월", style = MaterialTheme.typography.bodySmall, color = PaperColors.Ink)
    }
}

@Composable
private fun NewDiaryCard(onClick: () -> Unit) {
    Box(
        Modifier.fillMaxWidth().aspectRatio(148f / 210f).clip(PaperShapes.Card)
            .border(2.dp, PaperColors.AccentSoft, PaperShapes.Card).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(Icons.Default.Add, null, tint = PaperColors.Accent)
            Text("새 다이어리", color = PaperColors.Ink, style = MaterialTheme.typography.labelLarge)
        }
    }
}

/** 이름 · 표지 5색. 기간은 고르지 않아요 — 빈 페이지 한 장으로 시작해서 '+'로 늘려요 */
@Composable
private fun NewDiaryDialog(onDone: (String, Int) -> Unit, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf("") }
    var cover by remember { mutableIntStateOf(0) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("새 다이어리") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("이름") }, singleLine = true)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    COVERS.forEachIndexed { i, c ->
                        Box(
                            Modifier.size(32.dp).clip(CircleShape).background(Color(c.toInt()))
                                .border(if (i == cover) 3.dp else 1.dp, if (i == cover) PaperColors.Accent else PaperColors.Line, CircleShape)
                                .clickable { cover = i }
                        )
                    }
                }
                Text("빈 페이지 한 장으로 시작해요. 페이지는 + 로 늘리고, 달력·할 일 같은 위젯을 원하는 대로 넣으세요.",
                    style = MaterialTheme.typography.bodySmall, color = PaperColors.Ink)
            }
        },
        confirmButton = { TextButton({ onDone(name, cover) }) { Text("만들기") } },
        dismissButton = { TextButton(onDismiss) { Text("취소") } },
    )
}
