package app.paperdiary.core.media

/** media/ 안 파일 하나 */
data class MediaFile(val name: String, val lastModified: Long)

/** 그림 이름 규칙: "b:이름" = 앱에 든 기본 그림 / "m:<해시>" = 내 그림 (files/media/<해시>.png|jpg) */
object MediaRef {
    fun builtin(name: String) = "b:$name"
    fun mine(hash: String) = "m:$hash"
    fun hashOf(ref: String?): String? = ref?.takeIf { it.startsWith("m:") }?.drop(2)
    fun builtinName(ref: String?): String? = ref?.takeIf { it.startsWith("b:") }?.drop(2)
}

object MediaRules {
    const val DAY_MS = 24L * 60 * 60 * 1000
    const val HOUR_MS = 60L * 60 * 1000

    /**
     * ⑫-6 · ⑬-5′ · ⑭-5 쓰지 않는 파일 정리.
     * - used: 사진·스티커·속지 배경·템플릿 배경·pinned·가져오는 중·되돌리기 목록·복원 중 해시를 모두 합친 것
     * - 하루 유예: 쓰지 않는 파일도 하루 지나야 지워요
     * - tmp: 지금 돌고 있는 작업의 tmp는 두고, 주인 없는 tmp만 1시간 뒤에
     */
    fun sweepTargets(files: List<MediaFile>, used: Set<String>, activeTmp: Set<String>, now: Long): List<String> =
        files.filter { f ->
            val ext = f.name.substringAfterLast('.', "")
            val base = f.name.substringBeforeLast('.')
            when (ext) {
                "tmp" -> f.name !in activeTmp && f.lastModified < now - HOUR_MS
                "jpg", "png" -> base !in used && f.lastModified < now - DAY_MS
                else -> false
            }
        }.map { it.name }

    /** ⑭ 휴지통: 7일 지난 속지 */
    const val TRASH_DAYS = 7
    fun trashExpired(trashedAt: Long?, now: Long) = trashedAt != null && now - trashedAt > TRASH_DAYS * DAY_MS
}
