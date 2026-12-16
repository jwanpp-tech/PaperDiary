package app.paperdiary.ui.binder

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow

/** 펜 도구가 붙는 자리 */
enum class Dock(val label: String, val note: String) {
    LEFT("왼쪽", "오른손잡이에게 편해요"),
    RIGHT("오른쪽", "왼손잡이에게 편해요"),
    TOP("위", "가로로 길게"),
    BOTTOM("아래", "엄지로 닿기 쉬워요"),
    TUCK("접어 두기", "작은 펜 단추만 남아요"),
}

/** 보기 설정 (기기에만 저장 · 백업 대상 아님): 두 면 보기, 펜 도구 자리·고정 */
class ViewPrefs private constructor(ctx: Context) {
    private val sp = ctx.getSharedPreferences("view", Context.MODE_PRIVATE)

    val twoPage = MutableStateFlow(sp.getBoolean(K_TWO, true))          // 기본: 두 면
    val dock = MutableStateFlow(runCatching { Dock.valueOf(sp.getString(K_DOCK, null) ?: "") }.getOrDefault(Dock.LEFT))
    val pinned = MutableStateFlow(sp.getBoolean(K_PIN, true))

    fun setTwoPage(v: Boolean) { twoPage.value = v; sp.edit().putBoolean(K_TWO, v).apply() }
    fun setDock(v: Dock) { dock.value = v; sp.edit().putString(K_DOCK, v.name).apply() }
    fun setPinned(v: Boolean) { pinned.value = v; sp.edit().putBoolean(K_PIN, v).apply() }

    companion object {
        private const val K_TWO = "twoPage"
        private const val K_DOCK = "dock"
        private const val K_PIN = "pinned"
        @Volatile private var inst: ViewPrefs? = null
        fun of(ctx: Context): ViewPrefs = inst ?: synchronized(this) { inst ?: ViewPrefs(ctx.applicationContext).also { inst = it } }
    }
}
