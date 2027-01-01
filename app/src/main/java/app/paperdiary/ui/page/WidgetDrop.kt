package app.paperdiary.ui.page

import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import app.paperdiary.core.geom.Pt

/**
 * 위젯을 끌어 다른 속지에 놓기 (#259). 펼친 옆 속지와 오른쪽 인덱스 탭이 놓을 자리예요.
 * 좌표는 모두 창 기준 px.
 */
object WidgetDrop {
    /** [toMm]이 있으면 속지(놓은 자리로), 없으면 인덱스 탭(빈자리로) */
    class Target(val key: String, val bounds: Rect, val toMm: ((Offset) -> Pt)?)

    private val targets = LinkedHashMap<Any, Target>()

    /** 끌고 있는 위젯 아래의 놓을 자리 (탭 강조용) */
    var hover by mutableStateOf<String?>(null)

    fun put(owner: Any, t: Target) { targets[owner] = t }
    fun remove(owner: Any) { targets.remove(owner) }

    /** 속지를 먼저 봐요. 자기 속지([from]) 위면 null = 그 속지 안에서 옮기기 */
    fun find(at: Offset, from: String): Target? {
        val all = targets.values.filter { !it.bounds.isEmpty && it.bounds.contains(at) }
        if (all.any { it.key == from && it.toMm != null }) return null
        return all.firstOrNull { it.toMm != null && it.key != from } ?: all.firstOrNull { it.key != from }
    }
}

/** 이 칸을 위젯을 놓을 자리로 알려요. [toMm]은 창 좌표 → 그 속지 mm */
fun Modifier.widgetDropTarget(key: String, toMm: ((Offset) -> Pt)? = null): Modifier = composed {
    val owner = remember { Any() }
    DisposableEffect(owner) { onDispose { WidgetDrop.remove(owner) } }
    onGloballyPositioned { c ->
        val b = c.boundsInWindow()
        WidgetDrop.put(owner, WidgetDrop.Target(key, b, toMm?.let { f -> { w: Offset -> f(Offset(w.x - b.left, w.y - b.top)) } }))
    }
}
