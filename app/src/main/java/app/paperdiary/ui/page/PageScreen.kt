package app.paperdiary.ui.page

import android.Manifest
import android.graphics.Matrix
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.viewmodel.compose.viewModel
import app.paperdiary.R
import app.paperdiary.core.binder.Leaf
import app.paperdiary.core.db.PaperBg
import app.paperdiary.core.geom.Paper
import app.paperdiary.core.geom.Pt
import app.paperdiary.core.media.MediaRef
import app.paperdiary.core.pen.PenKind
import app.paperdiary.data.db.FreeItemEntity
import app.paperdiary.data.db.FreeKind
import app.paperdiary.data.db.WidgetEntity
import app.paperdiary.core.geom.PageUnits
import app.paperdiary.graph
import app.paperdiary.ink.InkCompat
import app.paperdiary.ui.drawer.StickerDrawer
import app.paperdiary.ui.theme.PaperColors
import app.paperdiary.ui.widgets.PhotoCropDialog
import app.paperdiary.ui.widgets.WidgetLook
import app.paperdiary.ui.widgets.drawPageWidget as drawWidget
import kotlinx.coroutines.delay
import java.time.LocalDate

@Composable
fun PageScreen(pageId: String, leaf: Leaf, active: Boolean, panSpread: (Float, Float) -> Boolean, onTurn: (Int) -> Unit = {}, ppm: Float, ox: Float, oy: Float) {
    val ctx = LocalContext.current
    val g = ctx.graph
    val vm: PageViewModel = viewModel(key = pageId) { PageViewModel(g, pageId) }
    val page by vm.page.collectAsState()
    val widgets by vm.widgets.collectAsState()
    val items by vm.items.collectAsState()
    val ink by vm.ink.collectAsState()
    val hidden by vm.hidden.collectAsState()
    val tool by vm.tool.collectAsState()
    val lassoSel by vm.lassoSel.collectAsState()
    val preview by vm.lassoPreview.collectAsState()
    val selection by vm.selection.collectAsState()
    val itemPreview by vm.itemPreview.collectAsState()
    val events by vm.events.collectAsState()
    val weekStart by vm.weekStart.collectAsState()
    val weeks by vm.weeks.collectAsState()
    val monthBars by vm.monthBars.collectAsState()
    val retroStyle by vm.retroStyle.collectAsState()
    var expense by remember { mutableStateOf<TapResult.Expense?>(null) }
    expense?.row?.let { row ->
        var value by remember(row) { mutableStateOf(row.amount?.toString().orEmpty()) }
        AlertDialog({ expense = null }, title = { Text("지출 금액 확인") },
            text = { OutlinedTextField(value, { value = it.filter { c -> c in '0'..'9' } },
                label = { Text("금액(원)") }, supportingText = { Text(row.memo ?: "인식 준비 중 · 직접 입력 가능") }) },
            confirmButton = { TextButton({
                value.toLongOrNull()?.let { vm.confirmExpense(row.inkGroupId, it) }
                expense = null
            }, enabled = value.toLongOrNull() != null) { Text("확인") } },
            dismissButton = { TextButton({ expense = null }) { Text("취소") } })
    }
    var moodPick by remember { mutableStateOf<TapResult.PickMood?>(null) }
    var habitsOpen by remember { mutableStateOf(false) }
    val pomodoro by vm.pomodoroEnd.collectAsState()
    val clip by StrokeClipboard.clip.collectAsState()

    var loop by remember { mutableStateOf<List<Pt>>(emptyList()) }
    var moving by remember(vm) { mutableStateOf<String?>(null) }
    var chosen by remember(vm) { mutableStateOf<Leaf?>(null) }
    var dropKey by remember(vm) { mutableStateOf<String?>(null) }      // 끌어 놓은 속지 (#259)
    var dropAt by remember(vm) { mutableStateOf<Pt?>(null) }
    moving?.let { widgetId ->
        page?.diaryId?.let { book ->
            val state by remember(book) { g.binder.spine(book) }.collectAsState(null)
            state?.let { (diary, pages) ->
                val options = pages.filter { it.key != leaf.key }
                val target = chosen ?: dropKey?.let { k -> options.firstOrNull { it.key == k } }
                if (target == null && dropKey != null) {
                    LaunchedEffect(Unit) { dropKey = null; dropAt = null; moving = null }
                } else if (target == null) {
                    AlertDialog({ moving = null }, title = { Text("다른 속지로 옮기기") },
                        text = {
                            if (options.isEmpty()) Text("옮길 다른 속지가 없어요")
                            else androidx.compose.foundation.lazy.LazyColumn {
                                items(options.size) { index ->
                                    val option = options[index]
                                    TextButton({ chosen = option }, Modifier.fillMaxWidth()) {
                                        Text(option.label.ifBlank { option.kind.name + " " + option.dateText })
                                    }
                                }
                            }
                        }, confirmButton = { TextButton({ moving = null }) { Text("취소") } })
                } else {
                    val targetId = g.binder.pageIdOf(diary, target)
                    val dest = viewModel<PageViewModel>(key = targetId) { PageViewModel(g, targetId) }
                    LaunchedEffect(widgetId, targetId) {
                        vm.moveWidgetTo(widgetId, diary, target, dest, dropAt)
                        chosen = null
                        dropKey = null
                        dropAt = null
                        moving = null
                    }
                }
            }
        }
    }
    var menu by remember { mutableStateOf<Pair<Target, Offset>?>(null) }
    var drawerOpen by remember { mutableStateOf(false) }
    var cropOf by remember { mutableStateOf<String?>(null) }
    var textAt by remember { mutableStateOf<Pt?>(null) }
    var photoTarget by remember { mutableStateOf<String?>(null) }
    var calendarAllowed by remember { mutableStateOf(g.calendar.hasPermission()) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val hasBlocks = active && widgets.any { it.type == app.paperdiary.data.db.WidgetType.DAY_TIMELINE && it.spanW == 4 }
    LaunchedEffect(hasBlocks) {
        while (hasBlocks) {
            now = System.currentTimeMillis()
            delay(60000L - now % 60000L)
        }
    }
    LaunchedEffect(pomodoro.isNotEmpty()) { while (pomodoro.isNotEmpty()) { now = System.currentTimeMillis(); delay(1000) } }
    LaunchedEffect(Unit) { vm.toast.collect { android.widget.Toast.makeText(ctx, it, android.widget.Toast.LENGTH_SHORT).show() } }

    val pickPhoto = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        val t = photoTarget; if (uri != null && t != null) vm.setPhoto(t, uri); photoTarget = null
    }
    val askCalendar = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        calendarAllowed = ok
        if (ok) vm.refreshCalendar() else ctx.startActivity(   // '다시 묻지 않음'이면 앱 설정으로
            android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", ctx.packageName, null))
        )
    }
    fun launchPhoto(id: String) { photoTarget = id; pickPhoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }

    val p = page
    val pageDate = p?.date?.let { runCatching { LocalDate.parse(it) }.getOrNull() }

    val units = rememberUpdatedState(Triple(ppm, ox, oy))
    BoxWithConstraints(Modifier.fillMaxSize().widgetDropTarget(leaf.key) { o -> units.value.let { (s, x0, y0) -> PageUnits(s, x0, y0).mm(o.x, o.y) } }) {
        val density = LocalDensity.current
        val W = constraints.maxWidth.toFloat(); val H = constraints.maxHeight.toFloat()
        fun toScreen(m: Pt) = Offset(ox + m.x * ppm, oy + m.y * ppm)

        val spreadPan = rememberUpdatedState(panSpread)

        // 1. 종이 + 배경 그림
        val artBmp = rememberMedia(MediaRef.hashOf(p?.art), (Paper.WIDTH_MM * ppm).toInt())
        Canvas(Modifier.fillMaxSize()) { translate(ox, oy) { drawPaper(p?.background ?: PaperBg.PLAIN, p?.art, ppm, artBmp) } }

        // 2. 위젯·사진 (칸에 붙음)
        widgets.forEach { w ->
            val b = w.box()
            val drag = itemPreview.takeIf { selection == Sel.Widget(w.id) }
            val photo = rememberMedia(w.photo, (b.width * ppm).toInt())
            Canvas(
                Modifier.offset { IntOffset((ox + (b.left + (drag?.x ?: 0f)) * ppm).toInt(), (oy + (b.top + (drag?.y ?: 0f)) * ppm).toInt()) }
                    .size(with(density) { (b.width * ppm).toDp() }, with(density) { (b.height * ppm).toDp() })
                    .graphicsLayer { rotationZ = w.angle }
            ) {
                drawWidget(w, ppm, WidgetLook(pageDate, events, calendarAllowed, photo, pomodoro[w.id], now, weekStart, weeks, retroStyle, monthBars))
                if (selection == Sel.Widget(w.id)) drawRect(PaperColors.Accent, style = Stroke(2f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f))))
            }
        }

        // 3. 스티커·글상자 (자유 회전, 늘 속지 소속)
        items.forEach { f -> FreeItemView(f, ppm, ox, oy, itemPreview.takeIf { selection == Sel.Item(f.id) }, selection == Sel.Item(f.id)) }

        // 4·5. 형광펜 → 펜 (위젯 소속 획은 위젯 변환을 따라가요)
        val byId = widgets.associateBy { it.id }
        Canvas(Modifier.fillMaxSize()) {
            drawIntoCanvas { c ->
                ink.forEach { item ->
                    if (item.row.id in hidden) return@forEach
                    val m = Matrix()
                    item.row.ownerId?.let(app.paperdiary.core.CalendarInk::base)?.let(byId::get)?.let { w ->
                        val b = w.box()
                        m.postTranslate(b.left, b.top); m.postRotate(w.angle, b.center.x, b.center.y)
                        if (selection == Sel.Widget(w.id)) itemPreview?.let { d -> m.postTranslate(d.x, d.y) }
                    }
                    if (item.row.id in lassoSel) preview?.let { x -> m.postScale(x.k, x.k, x.anchor.x, x.anchor.y); m.postTranslate(x.dx, x.dy) }
                    m.postScale(ppm, ppm); m.postTranslate(ox, oy)
                    InkCompat.draw(c.nativeCanvas, item.stroke, m)
                }
            }
            // 올가미 고리 + 선택 상자
            if (loop.size > 1) drawPath(Path().apply { loop.forEachIndexed { i, q -> toScreen(q).let { if (i == 0) moveTo(it.x, it.y) else lineTo(it.x, it.y) } } },
                PaperColors.Accent, style = Stroke(3f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 10f))))
            vm.lassoBounds()?.takeIf { lassoSel.isNotEmpty() }?.let { b0 ->
                val x = preview ?: LassoXf(anchor = Pt(b0.left, b0.top))
                val tl = toScreen(x.apply(Pt(b0.left, b0.top))); val br = toScreen(x.apply(Pt(b0.right, b0.bottom)))
                drawRect(PaperColors.Accent, tl, Size(br.x - tl.x, br.y - tl.y), style = Stroke(2f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f))))
                drawCircle(PaperColors.Accent, 14f, br)
            }
        }

        // 6. 맨 위: 터치 층 (S펜·손가락)
        val st = rememberUpdatedState(Triple(ppm, ox, oy))
        val geo = rememberUpdatedState(Triple(ppm, W, H))
        val turn = rememberUpdatedState(onTurn)
        var swipe by remember { mutableFloatStateOf(0f) }
        var cursor by remember(vm) { mutableStateOf<Pt?>(null) }
        val callbacks = remember(vm) {
            object : InkLayerView.Callbacks {
                override val tool get() = vm.tool.value
                override val fingerDraw get() = vm.fingerDraw.value
                override val penKind get() = vm.penKind.value
                override val penColor get() = vm.pen.drawColor
                override val penSizeMm get() = vm.pen.sizeMm
                override fun screenToMm(x: Float, y: Float) = st.value.let { (s, ox0, oy0) -> PageUnits(s, ox0, oy0).mm(x, y) }
                override fun screenToWorld() = st.value.let { (s, left, top) ->
                    val origin = PageUnits(s, left, top).mm(0f, 0f)
                    Matrix().apply {
                        setScale(1f / s, 1f / s)
                        postTranslate(origin.x, origin.y)
                    }
                }
                override fun mmPerPx() = 1 / st.value.first
                override fun onInkFinished(stroke: androidx.ink.strokes.Stroke, kind: PenKind, color: Int, sizeMm: Float, startedAt: Long, done: () -> Unit) {
                    android.util.Log.d("PaperInk", "finished n="+stroke.inputs.size+" ppm="+st.value.first)
                    vm.onInkFinished(stroke, kind, color, sizeMm, startedAt, done)
                }
                override fun eraseMove(p: Pt) { cursor = p; vm.eraseMove(p) }
                override fun eraseEnd() { cursor = null; vm.eraseEnd() }
                override fun lassoLoop(points: List<Pt>, finished: Boolean) {
                    if (finished) { vm.lassoPickLoop(points); loop = emptyList() } else loop = points
                }
                override fun lassoHit(p: Pt): Int {
                    val b = vm.lassoBounds()?.takeIf { vm.lassoSel.value.isNotEmpty() } ?: return 0
                    val handle = 24f / st.value.first                    // 손잡이 반경 ≈ 24px
                    return when {
                        kotlin.math.hypot(p.x - b.right, p.y - b.bottom) < handle -> 2
                        p in b -> 1
                        else -> { vm.clearLasso(); 0 }
                    }
                }
                override fun lassoPreview(dx: Float, dy: Float, k: Float) {
                    val b = vm.lassoBounds() ?: return
                    vm.lassoPreview.value = LassoXf(dx, dy, k, Pt(b.left, b.top))
                }
                override fun lassoMoveEnd(dx: Float, dy: Float) { vm.lassoMove(dx, dy) }
                override fun lassoScaleEnd(k: Float) { vm.lassoBounds()?.let { vm.lassoScale(Pt(it.left, it.top), k) } }
                override fun tap(p: Pt) {
                    val widget = vm.hitWidget(p)
                    val edit = vm.tool.value == Tool.SELECT
                    if (widget != null && vm.hitItem(p) == null &&
                        (edit || widget.type == app.paperdiary.data.db.WidgetType.RETRO ||
                            (widget.type == app.paperdiary.data.db.WidgetType.MONTH_CAL && calendarAllowed))) {
                        if (edit) vm.selection.value = Sel.Widget(widget.id)
                        val (scale, left, top) = st.value
                        menu = Target.OnWidget(widget) to Offset(left + p.x * scale, top + p.y * scale)
                        return
                    }
                    when (val r = vm.tap(p, calendarAllowed)) {
                        is TapResult.PickPhoto -> launchPhoto(r.widgetId)
                        TapResult.NeedCalendar -> askCalendar.launch(Manifest.permission.READ_CALENDAR)
                        is TapResult.Expense -> expense = r
                        is TapResult.PickMood -> moodPick = r
                        TapResult.EditHabits -> habitsOpen = true
                        TapResult.None -> Unit
                    }
                }
                override fun longPress(p: Pt, screenX: Float, screenY: Float) { menu = (if (vm.tool.value == Tool.LASSO && StrokeClipboard.clip.value != null)
                        Target.Empty(p) else vm.longPress(p)) to Offset(screenX, screenY) }
                override fun pan(dxPx: Float, dyPx: Float) {
                    if (!spreadPan.value(dxPx, dyPx)) swipe += dxPx
                }
                override fun zoom(factor: Float, focusX: Float, focusY: Float) = Unit
                override fun gestureEnd() {
                    val w0 = geo.value.second
                    if (kotlin.math.abs(swipe) > w0 * 0.15f) turn.value(if (swipe < 0) 1 else -1)
                    swipe = 0f
                }
                override fun selectDragStart(p: Pt): Boolean = when (val s = vm.selection.value) {
                    is Sel.Item -> vm.hitItem(p)?.id == s.id
                    is Sel.Widget -> vm.hitWidget(p)?.id == s.id && vm.widgets.value.firstOrNull { it.id == s.id }?.locked == false
                    null -> false
                }
                override fun selectDrag(d: Pt, wx: Float, wy: Float) {
                    vm.itemPreview.value = d
                    WidgetDrop.hover = if (vm.selection.value is Sel.Widget) WidgetDrop.find(Offset(wx, wy), leaf.key)?.key else null
                }
                override fun selectDragEnd(d: Pt, wx: Float, wy: Float) {
                    WidgetDrop.hover = null
                    when (val s = vm.selection.value) {
                        is Sel.Item -> vm.moveItemBy(s.id, d)
                        is Sel.Widget -> {
                            val to = if (wx < 0f) null else WidgetDrop.find(Offset(wx, wy), leaf.key)
                            if (to == null) vm.moveWidgetBy(s.id, d)
                            else {                                       // 옆 속지·인덱스 탭에 놓음 → 그 속지로
                                vm.itemPreview.value = null
                                dropAt = to.toMm?.invoke(Offset(wx, wy))
                                dropKey = to.key
                                moving = s.id
                            }
                        }
                        null -> Unit
                    }
                }
            }
        }
        androidx.compose.runtime.key(vm) { AndroidView(
            factory = { InkLayerView(it, callbacks) },
            modifier = Modifier.fillMaxSize(),
            update = { v -> v.selectionAnchor = vm.lassoBounds()?.let { Pt(it.left, it.top) } },
        ) }
        cursor?.let { point ->
            Canvas(Modifier.fillMaxSize()) {
                drawCircle(Color(0x334490ED), vm.eraserRadius * ppm, toScreen(point))
                drawCircle(Color(0xFF255EA8), vm.eraserRadius * ppm, toScreen(point),
                    style = androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx()))
            }
        }

        // 스포이드 (DESIGN.md §5): 켜져 있으면 터치 층 위에서 누른 자리 색을 집어요
        if (tool == Tool.EYEDROPPER) EyedropperLayer(
            onPick = { c -> PenTools.useNewColor(c) },
            onPaper = { android.widget.Toast.makeText(ctx, "바탕색이에요", android.widget.Toast.LENGTH_SHORT).show() },
        )

        // 올가미 동작 막대
        val selBox = vm.lassoBounds()
        if (lassoSel.isNotEmpty() && selBox != null && preview == null && menu == null) {
            val at = toScreen(Pt(selBox.left, selBox.bottom))
            LassoBar(Modifier.offset {
                IntOffset(at.x.toInt().coerceIn(0, (W - 310.dp.toPx()).toInt().coerceAtLeast(0)),
                    (at.y + 16).toInt().coerceIn(0, (H - 52.dp.toPx()).toInt().coerceAtLeast(0)))
            }, vm)
        }

        // 길게 누르기 메뉴
        menu?.let { (target, at) ->
            Box(Modifier.offset { IntOffset(at.x.toInt(), at.y.toInt()) }) {
                DropdownMenu(true, { menu = null }) {
                    TargetMenu(target, vm, clip != null, onMove = { moving = it }, close = { menu = null }, onCrop = { cropOf = it }, onPhoto = ::launchPhoto, onText = { textAt = it })
                }
            }
        }

    }

    // 펜 도구 모음은 바인더 가장자리에 있어요. 지금 다루는 속지가 이 속지라고 알려 줘요
    if (active) DisposableEffect(vm) {
        val a = PageActions(vm, openStickers = { drawerOpen = true }, addWidget = { t -> vm.addWidget(t) { id -> if (t.isPhoto) launchPhoto(id) } })
        ActivePage.current.value = a
        onDispose { if (ActivePage.current.value === a) ActivePage.current.value = null }
    }

    if (drawerOpen) StickerDrawer(onPick = { ref -> drawerOpen = false; vm.placeSticker(ref, Pt(Paper.WIDTH_MM / 2, Paper.HEIGHT_MM / 2)) }, onDismiss = { drawerOpen = false })
    cropOf?.let { id -> widgets.firstOrNull { it.id == id }?.let { w -> PhotoCropDialog(w, onDone = { x, y, z -> vm.setCrop(id, x, y, z); cropOf = null }, onDismiss = { cropOf = null }) } }
    moodPick?.let { m ->
        MoodPicker(m.date, m.current,
            onPick = { lv -> vm.setMood(m.date, lv); moodPick = null },
            onClear = { vm.clearMood(m.date); moodPick = null },
            onDismiss = { moodPick = null })
    }
    if (habitsOpen) HabitsDialog(vm, onDismiss = { habitsOpen = false })
    textAt?.let { at ->
        var t by remember { mutableStateOf("") }
        AlertDialog({ textAt = null }, title = { Text("글상자") }, text = { OutlinedTextField(t, { t = it }) },
            confirmButton = { TextButton({ if (t.isNotBlank()) vm.addText(t, at); textAt = null }) { Text("넣기") } },
            dismissButton = { TextButton({ textAt = null }) { Text("취소") } })
    }
}

@Composable
internal fun FreeItemView(f: FreeItemEntity, ppm: Float, ox: Float, oy: Float, drag: Pt?, selected: Boolean) {
    val density = LocalDensity.current
    val dx = drag?.x ?: 0f; val dy = drag?.y ?: 0f
    val mod = Modifier
        .offset { IntOffset((ox + (f.x + dx) * ppm).toInt(), (oy + (f.y + dy) * ppm).toInt()) }
        .size(with(density) { (f.w * ppm).toDp() }, with(density) { (f.h * ppm).toDp() })
        .graphicsLayer { rotationZ = f.angle; scaleX = if (f.flip) -1f else 1f }
    Box(mod) {
        when (f.kind) {
            FreeKind.STICKER -> {
                val builtin = MediaRef.builtinName(f.sticker)
                val res = builtin?.let { stickerRes(it) }
                if (res != null) Image(painterResource(res), null, Modifier.fillMaxSize())
                else {
                    val bmp = rememberMedia(MediaRef.hashOf(f.sticker), (f.w * ppm).toInt())
                    if (bmp != null) Image(bmp, null, Modifier.fillMaxSize())
                    else Canvas(Modifier.fillMaxSize()) {   // ⑬-6 사진 빼고 복원 → 점선 틀 + "스티커 없음"
                        drawRect(PaperColors.Line, style = Stroke(2f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f))))
                    }
                }
            }
            FreeKind.TEXT -> Text(f.text.orEmpty(), color = PaperColors.Body)
        }
        if (selected) Canvas(Modifier.fillMaxSize()) { drawRect(PaperColors.Accent, style = Stroke(2f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f)))) }
    }
}

/** 그림 해시 → 지금 크기에 맞는 비트맵 (없으면 null) */
@Composable
fun rememberMedia(hash: String?, targetPx: Int): ImageBitmap? {
    val g = LocalContext.current.graph
    val bucket = Integer.highestOneBit(targetPx.coerceAtLeast(64))           // 확대하면 더 큰 걸로 바꿔 읽어요
    return produceState<ImageBitmap?>(null, hash, bucket) {
        value = hash?.let { g.media.loadScaled(it, bucket * 2)?.asImageBitmap() }
    }.value
}

fun stickerRes(name: String): Int? = when (name) {
    "star" -> R.drawable.stk_star; "heart" -> R.drawable.stk_heart; "check" -> R.drawable.stk_check
    "exclaim" -> R.drawable.stk_exclaim; "question" -> R.drawable.stk_question
    "sun" -> R.drawable.stk_sun; "cloud" -> R.drawable.stk_cloud; "rain" -> R.drawable.stk_rain
    "snow" -> R.drawable.stk_snow; "rainbow" -> R.drawable.stk_rainbow
    "smile" -> R.drawable.stk_smile; "cry" -> R.drawable.stk_cry; "angry" -> R.drawable.stk_angry
    "sleepy" -> R.drawable.stk_sleepy; "flutter" -> R.drawable.stk_flutter
    "tape" -> R.drawable.stk_tape; "flower" -> R.drawable.stk_flower; "ribbon" -> R.drawable.stk_ribbon
    "clip" -> R.drawable.stk_clip; "arrow" -> R.drawable.stk_arrow
    else -> null
}

@Composable
private fun LassoBar(modifier: Modifier, vm: PageViewModel) {
    var colors by remember { mutableStateOf(false) }
    Surface(modifier, shadowElevation = 4.dp, shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp)) {
        Row {
            TextButton({ vm.lassoCut() }) { Text("잘라내기") }
            TextButton({ vm.lassoCopy() }) { Text("복사") }
            Box {
                TextButton({ colors = true }) { Text("색") }
                DropdownMenu(colors, { colors = false }) {
                    app.paperdiary.core.pen.PenSpec.PEN_COLORS.forEach { c ->
                        DropdownMenuItem({ Box(Modifier.size(24.dp).padding(2.dp)) { Canvas(Modifier.fillMaxSize()) { drawCircle(Color(c)) } } }, { vm.lassoColor(c); colors = false })
                    }
                }
            }
            TextButton({ vm.lassoDelete() }) { Text("삭제") }
        }
    }
}

@Composable
private fun TargetMenu(
    t: Target, vm: PageViewModel, canPaste: Boolean, onMove: (String) -> Unit, close: () -> Unit,
    onCrop: (String) -> Unit, onPhoto: (String) -> Unit, onText: (Pt) -> Unit,
) {
    when (t) {
        is Target.OnWidget -> {
            val all by vm.widgets.collectAsState()
            val w = all.firstOrNull { it.id == t.w.id } ?: t.w
            val choices = w.type.sizes.filterNot { it == (w.spanW to w.spanH) }
            val title = if (choices.isEmpty()) "고정 크기" else "크기 바꾸기 · 현재"
            Text("$title " + w.spanW + " × " + w.spanH + "칸",
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                color = PaperColors.Accent,
                fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
            )
            choices.forEach { (cols, rows) ->
                val fits = vm.fits(w, cols, rows, all)
                DropdownMenuItem(
                    text = { Text("$cols × $rows 칸" + if (fits) "으로 변경" else " · 공간 부족") },
                    enabled = fits,
                    onClick = { close(); vm.resize(w.id, cols, rows) },
                )
            }
            androidx.compose.material3.HorizontalDivider()
            if (w.type == app.paperdiary.data.db.WidgetType.MONTH_CAL) {
                val bars by vm.monthBars.collectAsState()
                MenuItem(if (bars) "날짜별 일정으로 보기" else "가로 바로 연결하기", close) {
                    vm.setMonthBars(!bars)
                }
            }
            if (!w.locked) MenuItem("옮기기 (손 도구)", close) {
                vm.tool.value = Tool.SELECT
                vm.selection.value = Sel.Widget(w.id)
            }
            if (!w.locked) MenuItem("다른 속지로 옮기기", close) { onMove(w.id) }
            if (w.type == app.paperdiary.data.db.WidgetType.RETRO) {          // §6-2 회고 모양 (모든 회고 칸에 같이 적용)
                MenuItem("KPT 짧게 · 설명 보기", close) { vm.showRetroHelp() }
                app.paperdiary.core.weekly.RetroStyle.entries.forEach { s ->
                    MenuItem("회고 모양: ${s.label}" + if (vm.retroStyle.value == s) " ✓" else "", close) { vm.setRetroStyle(s) }
                }
            }
            if (w.type.needsAnchor && vm.page.value?.date == null) {         // 날짜 없는 페이지의 일정·위클리 위젯: 날짜 옮기기
                val (prev, next) = when (w.type) {
                    app.paperdiary.data.db.WidgetType.MONTH_CAL -> "지난달로" to "다음 달로"
                    app.paperdiary.data.db.WidgetType.DAY_TIMELINE -> "전날로" to "다음 날로"
                    else -> "지난주로" to "다음 주로"
                }
                MenuItem("◀ $prev", close) { vm.shiftCalendar(w.id, -1) }
                MenuItem("$next ▶", close) { vm.shiftCalendar(w.id, 1) }
            }
            if (w.type.isPhoto) {
                MenuItem("사진 맞추기", close) { onCrop(w.id) }
                MenuItem("사진 바꾸기", close) { onPhoto(w.id) }
                if (w.photo != null) MenuItem("사진 빼기", close) { vm.clearPhoto(w.id) }
            }
            if (w.type == app.paperdiary.data.db.WidgetType.POLAROID || w.type.isPhoto) {
                MenuItem("왼쪽으로 기울이기", close) { vm.tilt(w.id, -5f) }
                MenuItem("오른쪽으로 기울이기", close) { vm.tilt(w.id, 5f) }
            }
            MenuItem("맨 앞으로", close) { vm.toFront(w.id) }
            MenuItem("맨 뒤로", close) { vm.toBack(w.id) }
            MenuItem(if (w.locked) "잠금 풀기" else "잠그기", close) { vm.toggleLock(w.id) }
            MenuItem("지우기", close) { vm.deleteWidget(w.id) }
        }
        is Target.OnItem -> {
            val f = t.f
            MenuItem("옮기기 (손 도구)", close) { vm.tool.value = Tool.SELECT; vm.selection.value = Sel.Item(f.id) }
            MenuItem("크게", close) { vm.scaleItem(f.id, 1.25f) }
            MenuItem("작게", close) { vm.scaleItem(f.id, 0.8f) }
            MenuItem("15° 돌리기", close) { vm.rotateItem(f.id, 15f) }
            MenuItem("-15° 돌리기", close) { vm.rotateItem(f.id, -15f) }
            MenuItem("좌우 뒤집기", close) { vm.flipItem(f.id) }
            MenuItem("맨 앞으로", close) { vm.itemToFront(f.id) }
            MenuItem("맨 뒤로", close) { vm.itemToBack(f.id) }
            MenuItem("복제", close) { vm.duplicateItem(f.id) }
            MenuItem("지우기", close) { vm.deleteItem(f.id) }
        }
        is Target.Empty -> {
            if (canPaste) MenuItem("붙여넣기", close) { vm.paste(t.at) }
            val all by vm.widgets.collectAsState()
            val taken = all.map { app.paperdiary.core.geom.Cells(it.col, it.row, it.spanW, it.spanH) }
            WIDGET_MENU.forEach { (type, label) ->
                Text(label, Modifier.padding(horizontal = 16.dp, vertical = 6.dp), color = PaperColors.Accent)
                type.sizes.forEach { size ->
                    val (cols, rows) = size
                    val fits = app.paperdiary.core.geom.Cells(0, 0, cols, rows).covering(t.at, taken) != null
                    DropdownMenuItem(
                        text = { Text("$cols × $rows 칸" + if (fits) "" else " · 공간 부족") },
                        leadingIcon = { WidgetThumbnail(type, size) },
                        enabled = fits,
                        onClick = {
                            close()
                            vm.addWidgets(listOf(type), t.at, size) { if (type.isPhoto) onPhoto(it.first()) }
                        },
                    )
                }
            }
            MenuItem("글상자 넣기", close) { onText(t.at) }
            if (StrokeClipboard.clip.value != null) MenuItem("클립보드 비우기", close) { StrokeClipboard.cancel() }
        }
    }
}

@Composable
private fun MenuItem(label: String, close: () -> Unit, f: () -> Unit) = DropdownMenuItem({ Text(label) }, { close(); f() })

@Composable
private fun WidgetThumbnail(type: app.paperdiary.data.db.WidgetType, dimensions: Pair<Int, Int>) {
    val (cols, rows) = dimensions
    val widget = remember(type, dimensions) { WidgetEntity("preview", "", type, 0, 0, cols, rows) }
    val look = remember { WidgetLook(LocalDate.now(), emptyList(), false, null, null, System.currentTimeMillis()) }
    Canvas(Modifier.size(112.dp, 80.dp).padding(4.dp)) {
        val b = widget.box()
        val scale = minOf(size.width / b.width, size.height / b.height)
        translate((size.width - b.width * scale) / 2, (size.height - b.height * scale) / 2) {
            val bounds = androidx.compose.ui.geometry.Size(b.width * scale, b.height * scale)
            drawRect(PaperColors.Paper, size = bounds)
            drawWidget(widget, scale, look)
            drawRect(PaperColors.Line, size = bounds, style = Stroke(1.dp.toPx()))
        }
    }
}
