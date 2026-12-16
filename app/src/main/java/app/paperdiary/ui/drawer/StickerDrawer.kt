package app.paperdiary.ui.drawer

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import app.paperdiary.core.media.MediaRef
import app.paperdiary.core.template.BuiltinStickers
import app.paperdiary.data.sticker.MakeResult
import app.paperdiary.graph
import app.paperdiary.ui.page.rememberMedia
import app.paperdiary.ui.page.stickerRes
import kotlinx.coroutines.launch

/**
 * ⑬-3 스티커 서랍 (하단 시트): 최근 · 기본 · 내 스티커 · ＋만들기
 * 톡 = 지금 보이는 속지 가운데에 25mm로 붙이기
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun StickerDrawer(onPick: (String) -> Unit, onDismiss: () -> Unit) {
    val g = LocalContext.current.graph
    val recent by g.stickers.recent().collectAsState(emptyList())
    val mine by g.stickers.mine().collectAsState(emptyList())
    var tab by remember { mutableIntStateOf(1) }
    var status by remember { mutableStateOf<String?>(null) }
    var handCut by remember { mutableStateOf<android.graphics.Bitmap?>(null) }
    val scope = rememberCoroutineScope()

    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        status = "스티커 만들기 준비 중…"
        scope.launch {
            when (val r = runCatching { g.stickers.makeFromPhoto(uri) }.getOrNull()) {
                is MakeResult.Done -> { status = null; tab = 2 }
                is MakeResult.CutByHand -> { status = null; handCut = r.source }
                null -> status = "만들지 못했어요"
            }
        }
    }

    ModalBottomSheet(onDismiss) {
        TabRow(tab) { listOf("최근", "기본", "내 스티커", "＋만들기").forEachIndexed { i, t -> Tab(tab == i, { tab = i }, text = { Text(t) }) } }
        when (tab) {
            3 -> Column(Modifier.fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("내 사진에서 피사체만 오려 스티커로 만들어요. 기기 안에서만 처리돼요.")
                Button({ pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) { Text("사진 고르기") }
                status?.let { Text(it) }
            }
            else -> {
                val refs: List<String> = when (tab) {
                    0 -> recent.map { it.ref }
                    1 -> BuiltinStickers.all.map(MediaRef::builtin)
                    else -> mine.map { it.ref }
                }
                LazyVerticalGrid(GridCells.Adaptive(64.dp), Modifier.heightIn(max = 420.dp).padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (tab == 1) BuiltinStickers.groups.forEach { (group, names) ->
                        item(span = { GridItemSpan(maxLineSpan) }) { Text(group) }
                        items(names) { n -> StickerCell(MediaRef.builtin(n), onPick) }
                    } else items(refs, key = { it }) { ref ->
                        StickerCell(ref, onPick, onLong = if (tab == 2) ({ scope.launch { g.stickers.hide(ref) } }) else null)
                    }
                }
            }
        }
        Spacer(Modifier.height(24.dp))
    }

    handCut?.let { src -> HandCutDialog(src, onDone = { bmp -> handCut = null; scope.launch { g.stickers.saveToDrawer(bmp); tab = 2 } }, onDismiss = { handCut = null }) }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun StickerCell(ref: String, onPick: (String) -> Unit, onLong: (() -> Unit)? = null) {
    val mod = Modifier.fillMaxWidth().aspectRatio(1f).combinedClickable(onLongClick = onLong, onClick = { onPick(ref) })
    val res = MediaRef.builtinName(ref)?.let(::stickerRes)
    if (res != null) Image(painterResource(res), null, mod)
    else rememberMedia(MediaRef.hashOf(ref), 128)?.let { Image(it, null, mod) } ?: Text("…", mod.clickable { onPick(ref) })
}
