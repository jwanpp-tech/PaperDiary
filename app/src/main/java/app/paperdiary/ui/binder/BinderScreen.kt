package app.paperdiary.ui.binder

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.zIndex
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.ui.draw.clipToBounds
import app.paperdiary.core.geom.SpreadView
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Today
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import app.paperdiary.core.binder.Leaf
import app.paperdiary.core.binder.Notes
import app.paperdiary.core.binder.PageKind
import app.paperdiary.core.binder.Placement
import app.paperdiary.core.geom.Paper
import app.paperdiary.data.TemplateChoice
import app.paperdiary.data.db.DiaryEntity
import app.paperdiary.graph
import app.paperdiary.ui.page.ActivePage
import app.paperdiary.ui.page.PageScreen
import app.paperdiary.ui.page.widgetDropTarget
import app.paperdiary.ui.page.Toolbar
import app.paperdiary.ui.theme.PaperColors
import app.paperdiary.ui.theme.PaperShapes
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import java.time.LocalDate
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BinderScreen(diaryId: String, onClose: () -> Unit, openToday: Boolean = false) {
    val ctx = LocalContext.current
    val g = ctx.graph
    val prefs = remember { ViewPrefs.of(ctx) }
    val vm: BinderViewModel = viewModel(key = diaryId) { BinderViewModel(g, diaryId) }
    val st by vm.state.collectAsState()
    val (diary, spine) = st ?: return
    val two by prefs.twoPage.collectAsState()
    val dock by prefs.dock.collectAsState()
    val pinned by prefs.pinned.collectAsState()

    // 두 쪽 템플릿 앞에 홀수 장이 있어도 양면은 함께 펼쳐요.
    val per = if (two) 2 else 1
    val groups = remember(spine, two) { app.paperdiary.core.binder.spreadsOf(spine, two) }
    fun spreadOf(leafIdx: Int) = groups.indexOfFirst { leafIdx in it }.coerceAtLeast(0)
    fun leavesOf(spread: Int) = groups.getOrNull(spread).orEmpty()
    fun sideOf(i: Int) = leavesOf(spreadOf(i)).indexOf(i).coerceAtLeast(0)
    val spreads = groups.size

    val startLeaf = remember(diaryId) { vm.startIndex(diary, spine, openToday).coerceIn(0, (spine.size - 1).coerceAtLeast(0)) }
    val pager = rememberPagerState(initialPage = spreadOf(startLeaf)) { spreads }
    val scope = rememberCoroutineScope()
    val snack = remember { SnackbarHostState() }
    val note by vm.note.collectAsState()
    val currentKey by vm.currentKey.collectAsState()
    val active by ActivePage.current.collectAsState()

    var menu by remember { mutableStateOf(false) }
    var settingsOpen by remember { mutableStateOf(false) }
    var showWidgets by remember { mutableStateOf(false) }
    var pickTemplate by remember { mutableStateOf(false) }
    var chosen by remember { mutableStateOf<TemplateChoice?>(null) }          // 템플릿 고른 뒤 → 자리 고르기
    var tocFor by remember { mutableStateOf<TocRequest?>(null) }              // 목차 화면이 열려 있으면 결과 받을 곳
    val hidden by remember(diaryId) { g.binder.hidden(diaryId) }.collectAsState(emptySet())
    var indexMenu by remember { mutableStateOf<Leaf?>(null) }
    var eraseOf by remember { mutableStateOf<Leaf?>(null) }
    var renameOf by remember { mutableStateOf<Leaf?>(null) }
    var dailyPick by remember { mutableStateOf(false) }
    var dockChooser by remember { mutableStateOf(false) }
    var focusSide by remember { mutableIntStateOf(sideOf(startLeaf)) }                         // 펼침에서 펜이 다루는 쪽 (0 왼쪽 · 1 오른쪽)

    val shown = leavesOf(pager.currentPage)
    val curIdx = shown.getOrElse(focusSide.coerceAtMost(shown.size - 1).coerceAtLeast(0)) { -1 }
    val current = spine.getOrNull(curIdx)
    /** 기간 없는 다이어리: 날짜 속지가 없고, 페이지를 '+'로 지금 페이지 뒤에 바로 넣어요 */
    val freeform = diary.months == 0

    // 넘김이 멈추면 펼친 속지들을 연다 (처음이면 행·기본 위젯 생성). 펜이 다루는 쪽을 마지막에
    LaunchedEffect(pager, spine, two) {
        val target = spine.indexOfFirst { it.key == vm.currentKey.value }
        if (target >= 0) {
            focusSide = sideOf(target)
            if (spreadOf(target) != pager.currentPage) pager.scrollToPage(spreadOf(target))
        }
        snapshotFlow { pager.settledPage }.distinctUntilChanged().collect { s ->
            val ls = leavesOf(s)
            if (focusSide !in ls.indices) focusSide = 0
            val f = ls.getOrNull(focusSide) ?: ls.firstOrNull()
            ls.filter { it != f }.forEach { vm.open(diary, spine[it]) }
            f?.let { vm.settled(diary, spine[it]) }
        }
    }
    // ④-6′ 끼우기·옮기기·보기 바꾸기에도 보던 속지에 남기
    LaunchedEffect(spine, currentKey, two) {
        val i = spine.indexOfFirst { it.key == currentKey }
        if (i < 0) return@LaunchedEffect
        focusSide = sideOf(i)
        if (spreadOf(i) != pager.currentPage) pager.scrollToPage(spreadOf(i))
    }
    LaunchedEffect(note) {
        val msg = note ?: return@LaunchedEffect
        val r = snack.showSnackbar(msg, actionLabel = if (msg == Notes.NO_DAILY_TODAY) "끼우기" else null)
        if (r == SnackbarResult.ActionPerformed) vm.insertDaily(diary, LocalDate.now())
        vm.note.value = null
    }
    fun goTo(leafIdx: Int) {
        if (leafIdx !in spine.indices) return
        vm.currentKey.value = spine[leafIdx].key
        scope.launch { pager.animateScrollToPage(spreadOf(leafIdx)) }
    }
    /** 펼침 s의 side 쪽을 만지면 펜 도구가 그 속지를 다뤄요 */
    fun focus(s: Int, side: Int) {
        if (s != pager.currentPage || side == focusSide) return
        val li = leavesOf(s).getOrNull(side) ?: return
        focusSide = side
        vm.settled(diary, spine[li])
    }

    Scaffold(
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = PaperColors.Desk),
                title = {
                    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(diary.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (shown.isNotEmpty()) Text(
                            (if (shown.size == 2) "${shown[0] + 1}–${shown[1] + 1}" else "${shown[0] + 1}") + " / ${spine.size}쪽",
                            style = MaterialTheme.typography.bodySmall, color = PaperColors.Muted,
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClose, Modifier.padding(start = 8.dp).clip(PaperShapes.Round).background(PaperColors.Paper)) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "책장")
                    }
                },
                actions = {
                    active?.vm?.let { page ->
                        val undo by page.history.canUndo.collectAsState()
                        val redo by page.history.canRedo.collectAsState()
                        IconButton({ page.undo() }, enabled = undo) { Icon(Icons.AutoMirrored.Filled.Undo, "실행취소") }
                        IconButton({ page.redo() }, enabled = redo) { Icon(Icons.AutoMirrored.Filled.Redo, "다시 실행") }
                    }
                    if (!freeform) IconButton({ vm.today(current, spine)?.let(::goTo) }) { Icon(Icons.Default.Today, "오늘") }
                    ViewToggle(two) { prefs.setTwoPage(it) }
                    Spacer(Modifier.width(8.dp))
                    Surface(
                        onClick = { pickTemplate = true }, shape = PaperShapes.Button, color = PaperColors.AccentSoft,
                        shadowElevation = 0.dp, modifier = Modifier.height(44.dp),
                    ) {
                        Box(Modifier.padding(horizontal = 18.dp), contentAlignment = Alignment.Center) {
                            Text(if (freeform) "+ 페이지" else "+ 속지", style = MaterialTheme.typography.labelLarge, color = PaperColors.Accent)
                        }
                    }
                    Box {
                        IconButton({ menu = true }) { Icon(Icons.Default.MoreHoriz, "속지 메뉴") }
                        DropdownMenu(menu, { menu = false }) {
                            DropdownMenuItem({ Text("설정 · 백업") }, { menu = false; settingsOpen = true })
                            DropdownMenuItem({ Text("위젯 추가 · 다시 만들기") }, {
                                menu = false
                                showWidgets = true
                            }, enabled = active != null)
                            if (current?.kind == PageKind.WEEKLY) DropdownMenuItem({ Text("이 주에 데일리 끼우기") }, { menu = false; dailyPick = true })
                            if (current?.kind == PageKind.FREE) {
                                DropdownMenuItem({ Text("제목 바꾸기") }, { menu = false; renameOf = current })
                                DropdownMenuItem({ Text("옮기기 (목차에서)") }, {
                                    menu = false; tocFor = TocRequest(exclude = current.key) { at -> vm.moveFree(diary, current, at) }
                                })
                                DropdownMenuItem({ Text("복제") }, { menu = false; vm.duplicate(diary, current, spine) })
                                DropdownMenuItem({ Text("휴지통으로") }, { menu = false; vm.trash(diary, current) })
                            }
                            shown.forEachIndexed { side, index ->
                                val leaf = spine[index]
                                if (leaf.key in hidden) {
                                    val suffix = if (!two) "" else if (side == 0) " · 왼쪽" else " · 오른쪽"
                                    DropdownMenuItem({ Text("인덱스에 다시 표시" + suffix) }, {
                                        menu = false
                                        scope.launch { g.binder.hide(diaryId, leaf.key, false) }
                                    })
                                }
                            }
                            if (current != null) {
                                DropdownMenuItem({ Text("완전히 지우기") }, { menu = false; eraseOf = current })
                            }
                            if (current != null) DropdownMenuItem({ Text("이 속지를 템플릿으로") }, {
                                menu = false; vm.saveAsTemplate(diary, current, current.label)
                            })
                            DropdownMenuItem({ Text("펜 도구 자리 고르기") }, { menu = false; dockChooser = true })
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                },
            )
        },
        snackbarHost = { SnackbarHost(snack) },
        containerColor = PaperColors.Desk,
    ) { pad ->
        DockedLayout(
            dock, pinned, Modifier.padding(pad).fillMaxSize(),
            onPin = { prefs.setPinned(!pinned) },
            onChooseDock = { dockChooser = true },
            onDrop = { prefs.setDock(it) },
            toolbar = { vertical, mod, grip, onPin, onChoose ->
                Toolbar(active, vertical, pinned, onPin, onChoose, mod, grip)
            },
        ) {
            if (spine.isEmpty()) {
                // 페이지를 모두 휴지통에 넣었을 때
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    TextButton({ pickTemplate = true }) { Text("+ 페이지 추가") }
                }
                return@DockedLayout
            }
            var view by remember(two, pager.currentPage) { mutableStateOf(SpreadView()) }
            BoxWithConstraints(Modifier.fillMaxSize().clipToBounds().pointerInput(two, pager.currentPage) {
                awaitEachGesture {
                    awaitFirstDown(false, pass = PointerEventPass.Initial)
                    var pinching = false
                    do {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val fingers = event.changes.filter { it.type == androidx.compose.ui.input.pointer.PointerType.Touch }
                        if (fingers.size >= 2 && fingers.size == event.changes.size) {
                            pinching = true
                            if (fingers.all { it.previousPressed }) {
                                val focus = event.calculateCentroid(false)
                                val pan = event.calculatePan()
                                view = view.change(event.calculateZoom(), focus.x - (size.width - 96.dp.toPx()) / 2f,
                                    focus.y - size.height / 2f, pan.x, pan.y, size.width - 128.dp.toPx(), size.height - 32.dp.toPx())
                            }
                        }
                        if (pinching) fingers.forEach { it.consume() }
                    } while (event.changes.any { it.pressed })
                }
            }.padding(16.dp), contentAlignment = Alignment.Center) {
                val density = LocalDensity.current
                val viewportW = constraints.maxWidth - with(density) { 96.dp.toPx() }
                val viewportH = constraints.maxHeight.toFloat()
                val tabsW = 96.dp
                val spineW = if (two) 16.dp else 0.dp
                val ratio = Paper.WIDTH_MM / Paper.HEIGHT_MM
                val pageW: Dp = minOf((maxWidth - tabsW - spineW) / per, maxHeight * ratio)
                val pageH: Dp = pageW / ratio
                val z = view.zoom
                val pw = with(density) { pageW.toPx() } * z
                val ph = with(density) { pageH.toPx() } * z
                val gap = with(density) { spineW.toPx() } * z
                val left = (viewportW - pw * per - gap) / 2 + view.x
                val top = (viewportH - ph) / 2 + view.y
                Row(verticalAlignment = Alignment.CenterVertically) {
                    HorizontalPager(
                        pager, Modifier.width(with(density) { viewportW.toDp() }).fillMaxHeight(),
                        key = { s -> leavesOf(s).joinToString("|") { spine[it].key } },
                        beyondViewportPageCount = 1, userScrollEnabled = false,
                    ) { s ->
                        val ls = leavesOf(s)
                        Box(Modifier.fillMaxSize().clipToBounds()) {
                            if (two && left + pw - gap * .55f < viewportW && left + pw + gap * 1.55f > 0f) {
                                BindingSpine(left + pw, top, gap, ph, z)
                            }
                            for (side in 0 until per) {
                                val x = left + side * (pw + gap)

                                // Limit the live Ink surface to the visible intersection.
                                val vx = x.roundToInt().coerceAtLeast(0)
                                val vy = top.roundToInt().coerceAtLeast(0)
                                val w = minOf(viewportW, x + pw) - vx
                                val h = minOf(viewportH, top + ph) - vy
                                if (w <= 0 || h <= 0) continue
                                val shape = when { !two -> PaperShapes.SinglePage; side == 0 -> PaperShapes.LeftPage; else -> PaperShapes.RightPage }
                                val li = ls.getOrNull(side)
                                Box(
                                    Modifier.offset { IntOffset(vx, vy) }.size(with(density) { w.toDp() }, with(density) { h.toDp() }).shadow(6.dp, shape).clip(shape).background(PaperColors.Paper)
                                        .pointerInput(s, side, spine, two) {
                                            awaitEachGesture { awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial); focus(s, side) }
                                        },
                                ) {
                                    if (li != null) {
                                        val leaf = spine[li]
                                        PageScreen(
                                            pageId = vm.pageId(diary, leaf), leaf = leaf, ppm = pw / Paper.WIDTH_MM, ox = x - vx, oy = top - vy,
                                            active = s == pager.currentPage && side == focusSide,
                                            panSpread = { dx, dy ->
                                                val z = view.zoom
                                                if (z > 1f) view = view.change(1f, 0f, 0f, dx, dy, viewportW, viewportH)
                                                z > 1f
                                            },
                                            onTurn = { d -> scope.launch { pager.animateScrollToPage((pager.currentPage + d).coerceIn(0, spreads - 1)) } },
                                        )
                                    } else {
                                        // 두 면에서 마지막 장의 뒷면: 새 페이지 자리
                                        TextButton({ pickTemplate = true }, Modifier.align(Alignment.Center)) {
                                            Text("+ 여기에 새 페이지", color = PaperColors.Muted)
                                        }
                                    }
                                }
                            }
                        }
                    }
                    PageIndex(spine, shown.toSet(), Modifier.width(tabsW).height(pageH), hidden = hidden, onHold = { indexMenu = it }, onJump = ::goTo, onAdd = { pickTemplate = true })
                }
            }
        }
    }

    if (dockChooser) DockChooser(dock, pinned, onDock = { prefs.setDock(it) }, onPinned = { prefs.setPinned(it) }, onDismiss = { dockChooser = false })

    if (settingsOpen) androidx.compose.ui.window.Dialog(
        onDismissRequest = { settingsOpen = false },
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)
    ) {
        app.paperdiary.ui.settings.SettingsScreen(onBack = { settingsOpen = false })
    }

    if (showWidgets) androidx.compose.material3.AlertDialog(
        onDismissRequest = { showWidgets = false },
        title = { Text("위젯 추가") },
        text = {
            androidx.compose.foundation.lazy.LazyColumn(Modifier.width(300.dp).heightIn(max = 360.dp)) {
                app.paperdiary.ui.page.WIDGET_MENU.forEach { (type, label) ->
                    item { TextButton({
                        showWidgets = false
                        active?.addWidget?.invoke(type)
                    }, Modifier.fillMaxWidth()) { Text(label) } }
                }
            }
        },
        confirmButton = { TextButton({ showWidgets = false }) { Text("닫기") } }
    )

    if (pickTemplate) TemplatePicker(onPick = { tpl ->
        pickTemplate = false
        if (freeform) {
            // 자리 고르기 없이 지금 페이지 바로 뒤에 (페이지가 하나도 없으면 맨 뒤)
            val at = if (spine.isEmpty()) vm.placement(Where.TAIL, spine, 0) else vm.placement(Where.AFTER_CURRENT, spine, curIdx.coerceIn(0, spine.lastIndex))
            vm.insertFree(diary, tpl, at) { }
        } else chosen = tpl
    }, onDismiss = { pickTemplate = false })

    chosen?.let { tpl ->
        WherePicker(onPick = { where ->
            chosen = null
            val insert: (Placement) -> Unit = { at -> vm.insertFree(diary, tpl, at) { } }
            if (where == Where.FROM_TOC) tocFor = TocRequest(exclude = null, done = insert)
            else insert(vm.placement(where, spine, curIdx.coerceAtLeast(0)))
        }, onDismiss = { chosen = null })
    }

    tocFor?.let { req ->
        TocPicker(spine, exclude = req.exclude,
            onPick = { index, before, list -> tocFor = null; req.done(vm.placementAt(list, index, before)) },
            onDismiss = { tocFor = null })
    }

    indexMenu?.let { leaf ->
        AlertDialog({ indexMenu = null }, title = { Text(leaf.label) }, text = {
            Column {
                TextButton({ indexMenu = null; renameOf = leaf }) { Text("이름 바꾸기") }
                if (leaf.isFree) TextButton({
                    indexMenu = null
                    tocFor = TocRequest(exclude = leaf.key) { at -> vm.moveFree(diary, leaf, at) }
                }) { Text("옮기기 (목차에서)") }
                TextButton({
                    indexMenu = null
                    scope.launch { g.binder.hide(diaryId, leaf.key, true) }
                }) { Text("인덱스에서 빼기 · 속지는 유지") }
                TextButton({
                    indexMenu = null
                    scope.launch { g.binder.trash(g.binder.open(diary, leaf)) }
                }) { Text("속지 지우기 · 휴지통으로") }
            }
        }, confirmButton = { TextButton({ indexMenu = null }) { Text("닫기") } })
    }
    eraseOf?.let { leaf ->
        AlertDialog({ eraseOf = null }, title = { Text("속지를 완전히 지울까요?") },
            text = { Text(leaf.label + "의 필기와 위젯을 휴지통 없이 지워요. 되돌릴 수 없어요.") },
            confirmButton = { TextButton({
                eraseOf = null
                scope.launch { g.binder.erasePages(listOf(g.binder.open(diary, leaf)), false) }
            }) { Text("완전히 지우기") } },
            dismissButton = { TextButton({ eraseOf = null }) { Text("취소") } })
    }
    renameOf?.let { leaf ->
        var t by remember(leaf.key) { mutableStateOf(leaf.label) }
        AlertDialog({ renameOf = null }, title = { Text("제목 바꾸기") },
            text = { OutlinedTextField(t, { t = it }, singleLine = true) },
            confirmButton = { TextButton({ scope.launch { g.binder.rename(g.binder.open(diary, leaf), t) }; renameOf = null }) { Text("바꾸기") } },
            dismissButton = { TextButton({ renameOf = null }) { Text("취소") } })
    }

    if (dailyPick && current != null) {
        val mon = LocalDate.parse(current.dateText)
        AlertDialog({ dailyPick = false }, title = { Text("데일리 끼울 날") }, text = {
            Column { (0L..6L).map(mon::plusDays).forEach { d ->
                TextButton({ dailyPick = false; vm.insertDaily(diary, d) }) { Text("${d.monthValue}/${d.dayOfMonth} ${d.dayOfWeek.getDisplayName(java.time.format.TextStyle.SHORT, java.util.Locale.KOREAN)}") }
            } }
        }, confirmButton = { TextButton({ dailyPick = false }) { Text("닫기") } })
    }
}

/** 한 면 / 두 면 */
@Composable
private fun ViewToggle(two: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.clip(PaperShapes.Button).background(PaperColors.Line).padding(3.dp)) {
        listOf(false to "한 면", true to "두 면").forEach { (v, label) ->
            val on = two == v
            Box(
                Modifier.height(38.dp).clip(PaperShapes.Button).background(if (on) PaperColors.Paper else Color.Transparent)
                    .clickable { onChange(v) }.padding(horizontal = 14.dp),
                contentAlignment = Alignment.Center,
            ) { Text(label, style = MaterialTheme.typography.labelLarge, color = if (on) PaperColors.Accent else PaperColors.Muted) }
        }
    }
}

/** 두 면 사이 제본 + 링 */
@Composable
private fun BindingSpine(x: Float, top: Float, gap: Float, height: Float, zoom: Float) {
    Canvas(Modifier.fillMaxSize().zIndex(1f)) {
        drawRect(PaperColors.Line, Offset(x, top), Size(gap, height))   // 그라데이션 없이 (DESIGN.md §1)
        val n = 6
        for (k in 0 until n) {
            val cy = top + height * (k + 1) / (n + 1)
            val rw = gap * 1.9f
            val rh = 6.dp.toPx() * zoom
            for (cx in listOf(x - gap * .28f, x + gap * 1.28f)) {
                drawCircle(PaperColors.Line, rh * .85f, Offset(cx, cy))
                drawCircle(PaperColors.Body, rh * .72f, Offset(cx, cy))
            }
            drawRoundRect(PaperColors.Desk, Offset(x + gap / 2 - rw / 2, cy - rh / 2), Size(rw, rh), CornerRadius(rh / 2))
            drawRoundRect(PaperColors.Muted, Offset(x + gap / 2 - rw / 2, cy - rh / 2), Size(rw, rh), CornerRadius(rh / 2), style = Stroke(1.dp.toPx() * zoom))
        }
    }
}

/**
 * 페이지 오른쪽 가장자리에 붙는 인덱스 탭.
 * 기간 다이어리는 달 칸막이만, 기간 없는 다이어리는 모든 페이지를 보여 줘요. 펼친 쪽 탭은 강조색(파랑)으로 더 튀어나와요.
 */
@Composable
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
private fun PageIndex(spine: List<Leaf>, shown: Set<Int>, modifier: Modifier, hidden: Set<String>, onHold: (Leaf) -> Unit, onJump: (Int) -> Unit, onAdd: () -> Unit) {
    val dated = spine.any { it.kind == PageKind.DIVIDER }
    val entries = spine.indices.filter { spine[it].key !in hidden && (!dated || spine[it].kind == PageKind.DIVIDER) }
    // 기간 다이어리: 지금 펼친 쪽이 속한 달 칸막이를 '지금'으로
    val currentEntries: Set<Int> = if (!dated) shown else shown.mapNotNull { s -> entries.lastOrNull { it <= s } }.toSet()
    Column(modifier.verticalScroll(rememberScrollState()).padding(top = 28.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        entries.forEachIndexed { n, i ->
            val on = i in currentEntries
            val leaf = spine[i]
            val dropHere = app.paperdiary.ui.page.WidgetDrop.hover == leaf.key        // 위젯을 끌어 이 탭 위에 (#259)
            Box(
                Modifier.widgetDropTarget(leaf.key).width(if (on || dropHere) 96.dp else 78.dp).height(44.dp).clip(PaperShapes.Tab)
                    .background(if (on) PaperColors.Accent else PaperColors.Paper)
                    .border(if (dropHere) 3.dp else 1.dp, if (on || dropHere) PaperColors.Accent else PaperColors.Line, PaperShapes.Tab)
                    .combinedClickable(onClick = { onJump(i) }, onLongClick = { onHold(leaf) }).padding(start = 10.dp, end = 8.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                Text(leaf.label, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    color = if (on) Color.White else PaperColors.Body)
            }
        }
        Box(
            Modifier.width(44.dp).height(40.dp).clip(PaperShapes.Tab).border(1.dp, PaperColors.Line, PaperShapes.Tab).clickable(onClick = onAdd),
            contentAlignment = Alignment.Center,
        ) { Text("+", style = MaterialTheme.typography.titleMedium, color = PaperColors.Accent) }
    }
}

/**
 * 펜 도구를 고른 가장자리에 붙이고, 속지는 남은 자리에 놓아요 (도구가 속지를 가리지 않게).
 * 고정을 끄면 손잡이를 끌어 놓은 곳에서 가장 가까운 가장자리로 옮겨 붙어요.
 */
@Composable
private fun DockedLayout(
    dock: Dock, pinned: Boolean, modifier: Modifier,
    onPin: () -> Unit, onChooseDock: () -> Unit, onDrop: (Dock) -> Unit,
    toolbar: @Composable (vertical: Boolean, mod: Modifier, grip: Modifier, onPin: () -> Unit, onChoose: () -> Unit) -> Unit,
    content: @Composable () -> Unit,
) {
    var area by remember { mutableStateOf(Rect.Zero) }
    var gripAt by remember { mutableStateOf(Offset.Zero) }
    var drag by remember { mutableStateOf(Offset.Zero) }
    var downAt by remember { mutableStateOf(Offset.Zero) }
    val grip = Modifier
        .onGloballyPositioned { gripAt = it.positionInRoot() }
        .pointerInput(pinned) {
            if (pinned) return@pointerInput
            detectDragGestures(
                onDragStart = { downAt = gripAt + it; drag = Offset.Zero },
                onDragEnd = {
                    val p = downAt + drag
                    val d = mapOf(
                        Dock.LEFT to p.x - area.left, Dock.RIGHT to area.right - p.x,
                        Dock.TOP to p.y - area.top, Dock.BOTTOM to area.bottom - p.y,
                    )
                    drag = Offset.Zero
                    onDrop(d.minBy { it.value }.key)
                },
                onDragCancel = { drag = Offset.Zero },
            ) { change, d -> change.consume(); drag += d }
        }
    val moving = Modifier.offset { IntOffset(drag.x.roundToInt(), drag.y.roundToInt()) }
    var tuckOpen by remember { mutableStateOf(false) }

    Box(modifier.onGloballyPositioned { area = it.boundsInRoot() }) {
        when (dock) {
            Dock.LEFT -> Row(Modifier.fillMaxSize()) {
                Box(Modifier.fillMaxHeight().padding(start = 16.dp, top = 8.dp, bottom = 16.dp), contentAlignment = Alignment.Center) {
                    toolbar(true, moving.width(68.dp), grip, onPin, onChooseDock)
                }
                Box(Modifier.weight(1f).fillMaxHeight()) { content() }
            }
            Dock.RIGHT -> Row(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f).fillMaxHeight()) { content() }
                Box(Modifier.fillMaxHeight().padding(end = 16.dp, top = 8.dp, bottom = 16.dp), contentAlignment = Alignment.Center) {
                    toolbar(true, moving.width(68.dp), grip, onPin, onChooseDock)
                }
            }
            Dock.TOP -> Column(Modifier.fillMaxSize()) {
                Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp), contentAlignment = Alignment.Center) {
                    toolbar(false, moving, grip, onPin, onChooseDock)
                }
                Box(Modifier.weight(1f).fillMaxWidth()) { content() }
            }
            Dock.BOTTOM -> Column(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f).fillMaxWidth()) { content() }
                Box(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 12.dp), contentAlignment = Alignment.Center) {
                    toolbar(false, moving, grip, onPin, onChooseDock)
                }
            }
            Dock.TUCK -> Box(Modifier.fillMaxSize()) {
                content()
                // 접어 두기: 오른쪽 아래 작은 펜 단추. 누르면 오른쪽 가장자리에 도구가 펼쳐져요
                if (tuckOpen) Box(Modifier.align(Alignment.CenterEnd).padding(end = 16.dp, bottom = 72.dp)) {
                    toolbar(true, Modifier.width(68.dp), Modifier, onPin, onChooseDock)
                }
                Surface(
                    onClick = { tuckOpen = !tuckOpen }, shape = PaperShapes.Round, color = PaperColors.AccentSoft, shadowElevation = 2.dp,
                    modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp).size(56.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) { Icon(Icons.Default.Edit, if (tuckOpen) "펜 도구 접기" else "펜 도구 펼치기", tint = PaperColors.Accent) }
                }
            }
        }
    }
}

/** 펜 도구 자리 고르기 (시안 'D · 펜 도구 자리 고르기') */
@Composable
private fun DockChooser(dock: Dock, pinned: Boolean, onDock: (Dock) -> Unit, onPinned: (Boolean) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("펜 도구, 어디에 둘까요?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text("고른 자리에 붙어서 고정돼요. 속지는 남은 자리에 맞춰 작아져서 도구에 가려지지 않아요.",
                    style = MaterialTheme.typography.bodyMedium, color = PaperColors.Muted)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Dock.entries.forEach { d ->
                        val on = d == dock
                        Column(
                            Modifier.width(86.dp).clip(PaperShapes.Card).clickable { onDock(d) }.padding(4.dp),
                            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            DockPreview(d, on)
                            Text(d.label, style = MaterialTheme.typography.titleMedium)
                            Text(d.note, style = MaterialTheme.typography.bodySmall, color = PaperColors.Muted, maxLines = 2)
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("자리 고정", style = MaterialTheme.typography.titleMedium)
                        Text("켜 두면 손바닥이나 펜이 스쳐도 도구가 움직이지 않아요. 끄면 손잡이를 끌어 다른 가장자리로 옮겨요.",
                            style = MaterialTheme.typography.bodySmall, color = PaperColors.Muted)
                    }
                    Switch(pinned, onPinned)
                }
            }
        },
        confirmButton = { TextButton(onDismiss) { Text("닫기") } },
    )
}

@Composable
private fun DockPreview(d: Dock, on: Boolean) {
    Canvas(
        Modifier.size(78.dp, 58.dp).clip(PaperShapes.Card).background(PaperColors.Line)
            .border(if (on) 3.dp else 0.dp, if (on) PaperColors.Accent else Color.Transparent, PaperShapes.Card)
    ) {
        val w = size.width; val h = size.height; val u = w / 24f
        val bar = if (on) PaperColors.Accent else PaperColors.AccentSoft
        val (bo, bs) = when (d) {
            Dock.LEFT -> Offset(2 * u, 3 * u) to Size(2 * u, h - 6 * u)
            Dock.RIGHT -> Offset(w - 4 * u, 3 * u) to Size(2 * u, h - 6 * u)
            Dock.TOP -> Offset(5 * u, 2 * u) to Size(w - 10 * u, 2 * u)
            Dock.BOTTOM -> Offset(5 * u, h - 4 * u) to Size(w - 10 * u, 2 * u)
            Dock.TUCK -> Offset(w - 5 * u, h - 5 * u) to Size(3 * u, 3 * u)
        }
        drawRoundRect(bar, bo, bs, CornerRadius(u))
        val (po, ps) = when (d) {
            Dock.LEFT -> Offset(6 * u, 2 * u) to Size(w - 8 * u, h - 4 * u)
            Dock.RIGHT -> Offset(2 * u, 2 * u) to Size(w - 8 * u, h - 4 * u)
            Dock.TOP -> Offset(3 * u, 6 * u) to Size(w - 6 * u, h - 8 * u)
            Dock.BOTTOM -> Offset(3 * u, 2 * u) to Size(w - 6 * u, h - 8 * u)
            Dock.TUCK -> Offset(2 * u, 2 * u) to Size(w - 4 * u, h - 4 * u)
        }
        drawRoundRect(PaperColors.Paper, po, ps, CornerRadius(u))
        drawLine(PaperColors.Line, Offset(po.x + ps.width / 2, po.y), Offset(po.x + ps.width / 2, po.y + ps.height), 2f)
    }
}

/** 목차 화면 요청. 옮기기면 옮기는 속지를 목록에서 빼고 자리를 계산해요 */
private class TocRequest(val exclude: String?, val done: (Placement) -> Unit)
