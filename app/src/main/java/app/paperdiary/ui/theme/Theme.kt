package app.paperdiary.ui.theme

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.paperdiary.R

/** DESIGN.md §2 바탕 · §4 글씨 색 · §5 강조색. 여기 없는 색은 DESIGN.md부터 고쳐요 (§9). */
object PaperColors {
    val Paper = Color(0xFFFAFAF8)        // §2 바탕 (속지·도구·카드)
    val Desk = Color(0xFFF1F1EE)         // §2 속지 바깥
    val Line = Color(0xFFE6E6E2)         // §2 줄·모눈·테두리·눌린 칸
    val Ink = Color(0xFF1F1F1F)          // §4 제목·월 숫자·아이콘
    val Body = Color(0xFF3A3A3A)         // §4 본문
    val Muted = Color(0xFF6B6B6B)        // §2 보조 글씨 (Desk 위 4.5:1 이상)
    val Accent = Color(0xFF3E5C8A)       // §5 화면 UI 강조색 (차분한 파랑) 하나만
    val AccentSoft = Color(0xFFE3E9F2)   // §2 강조 옅은 바탕 (고른 칸·주 버튼)
    val Sunday = Color(0xFFC0453A)       // §2 일요일·알림 (= 펜 빨강) · §3-4 확인 필요 글씨
    val Pending = Color(0xFFC9772E)      // §2 · §3-4 미확정 점 (= 펜 주황)
}

/** DESIGN.md §2 모양: 모서리는 고르게 조금만 둥글게 */
object PaperShapes {
    val Toolbar = RoundedCornerShape(16.dp)
    val Button = RoundedCornerShape(12.dp)
    val Card = RoundedCornerShape(12.dp)
    val ToolKey = RoundedCornerShape(12.dp)
    /** 두 면: 바깥쪽만 둥글고 제본 쪽은 직각 */
    val LeftPage = RoundedCornerShape(topStart = 8.dp, topEnd = 0.dp, bottomEnd = 0.dp, bottomStart = 8.dp)
    val RightPage = RoundedCornerShape(topStart = 0.dp, topEnd = 8.dp, bottomEnd = 8.dp, bottomStart = 0.dp)
    val SinglePage = RoundedCornerShape(8.dp)
    /** 페이지 옆에 붙는 인덱스 탭 */
    val Tab = RoundedCornerShape(topStart = 0.dp, topEnd = 8.dp, bottomEnd = 8.dp, bottomStart = 0.dp)
    val Round = CircleShape
}

/**
 * DESIGN.md §4 글꼴: 제목·월 숫자 = Pretendard(SemiBold·Bold), 그 밖 = 고운돋움 Regular. 이 둘만 써요.
 * 라이선스: SIL OFL 1.1 — assets/licenses/
 */
private val Title = FontFamily(Font(R.font.pretendard_semibold, FontWeight.SemiBold), Font(R.font.pretendard_bold, FontWeight.Bold))
private val Text = FontFamily(Font(R.font.gowun_dodum, FontWeight.Normal))

private val PaperType = Typography(
    headlineMedium = TextStyle(fontFamily = Title, fontWeight = FontWeight.Bold, fontSize = 40.sp, color = PaperColors.Ink),        // 월 숫자
    titleLarge = TextStyle(fontFamily = Title, fontWeight = FontWeight.SemiBold, fontSize = 22.sp, color = PaperColors.Ink),        // 속지·화면 제목
    titleMedium = TextStyle(fontFamily = Title, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, color = PaperColors.Ink),       // 화면 작은 제목
    bodyLarge = TextStyle(fontFamily = Text, fontSize = 14.sp, lineHeight = 21.sp),
    bodyMedium = TextStyle(fontFamily = Text, fontSize = 14.sp, lineHeight = 21.sp),
    bodySmall = TextStyle(fontFamily = Text, fontSize = 11.sp, lineHeight = 16.sp),
    labelLarge = TextStyle(fontFamily = Text, fontSize = 14.sp),
    labelMedium = TextStyle(fontFamily = Text, fontSize = 11.sp),
    labelSmall = TextStyle(fontFamily = Text, fontSize = 11.sp),
)

/**
 * 캔버스에 직접 그리는 글씨(위젯 안 달력·할 일, 속지 이름표)도 같은 두 글꼴로.
 * 앱 시작 때 백그라운드에서 한 번 읽어요. 다 읽기 전에 그려지는 글씨는 기본 고딕으로 나와요.
 */
object PaperTypeface {
    @Volatile private var title: android.graphics.Typeface? = null
    @Volatile private var text: android.graphics.Typeface? = null

    fun load(ctx: android.content.Context) {
        Thread {
            fun get(id: Int) = runCatching { androidx.core.content.res.ResourcesCompat.getFont(ctx, id) }.getOrNull()
            text = get(R.font.gowun_dodum)
            title = get(R.font.pretendard_bold)
        }.start()
    }

    /** weight 600 이상 = 제목(Pretendard Bold), 그 밖 = 본문(고운돋움) */
    fun applyTo(p: android.graphics.Paint, weight: Int) {
        val t = if (weight >= 600) title else text
        p.typeface = t ?: if (weight >= 600) android.graphics.Typeface.DEFAULT_BOLD else android.graphics.Typeface.DEFAULT
    }
}

@Composable
fun PaperTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = lightColorScheme(
            primary = PaperColors.Accent,
            onPrimary = Color.White,
            primaryContainer = PaperColors.AccentSoft,
            onPrimaryContainer = PaperColors.Accent,
            secondary = PaperColors.Accent,
            onSecondary = Color.White,
            secondaryContainer = PaperColors.AccentSoft,
            onSecondaryContainer = PaperColors.Accent,
            tertiary = PaperColors.Accent,
            background = PaperColors.Desk,
            onBackground = PaperColors.Body,
            surface = PaperColors.Paper,
            surfaceContainerLowest = PaperColors.Paper,
            surfaceContainerLow = PaperColors.Paper,
            surfaceContainer = PaperColors.Paper,
            surfaceContainerHigh = PaperColors.Paper,
            surfaceContainerHighest = PaperColors.Paper,
            surfaceVariant = PaperColors.Desk,
            onSurface = PaperColors.Body,
            onSurfaceVariant = PaperColors.Muted,
            outline = PaperColors.Line,
            outlineVariant = PaperColors.Line,
            error = PaperColors.Sunday,
        ),
        typography = PaperType,
        shapes = Shapes(
            extraSmall = RoundedCornerShape(4.dp),
            small = RoundedCornerShape(8.dp),
            medium = PaperShapes.Card,
            large = RoundedCornerShape(16.dp),
            extraLarge = RoundedCornerShape(20.dp),
        ),
        content = content,
    )
}
