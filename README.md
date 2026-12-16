# 종이 다이어리 — A 통합본 (v0.1.0-integration)

셋톡 방에서 합의한 코드 초안(① ~ ⑭)과 리뷰 수정을 **Android Studio에서 바로 열 수 있는 프로젝트 한 벌**로 묶었어요.
기준: 기획안 v1.2 (#276) · 마지막 확인 글 #285 · 2026-12-07

## 열기

1. Android Studio (Ladybug 이상) → **Open** → 이 `PaperDiary` 폴더
2. JDK 17 이상, Android SDK 35. Gradle 동기화가 끝나면 ▶ 실행 (갤럭시 S펜 기기 추천)
3. 테스트
   - 순수 규칙: `./gradlew :core:test` (휴대폰 필요 없음)
   - 기기 DB 이전: `app/src/androidTest/.../MigrationInstrumentedTest` ▶ (또는 `./gradlew :app:connectedDebugAndroidTest`)

## 구조

```
PaperDiary/
├ core/      ← 안드로이드에 기대지 않는 규칙 (JUnit으로 바로 검증)
│  ├ binder/   바인더 순서 · 목요일 규칙 · 오늘 탭 · 자유 속지 사이값/다시 번호 (④ ⑭)
│  ├ db/       DB v1→v9 이전 SQL 전부 + 새 설치 v9 모양 (Schema.kt)
│  ├ geom/     mm 좌표 · 위젯 회전 변환 · 올가미 판정 · 4×6 칸 (⑩)
│  ├ ink/      획 저장 형식 (InputCodec) — ink 라이브러리 형식에 기대지 않음
│  ├ backup/   manifest · zip 항목 검사 · 복원 전 검사 · 자동 백업 3개 규칙 (⑪)
│  ├ media/    쓰지 않는 그림 정리 규칙 · 휴지통 7일 (⑫ ⑬ ⑭)
│  ├ pen/      펜 3종 · 색 · 굵기 · 형광펜 투명도 (⑨)
│  └ template/ 기본 템플릿 · 기본 스티커 20종 목록 (⑬ ⑭)
└ app/
   ├ data/db/        엔티티 8개 · DAO · AppDatabase(v9) · Room 마이그레이션(= core Schema)
   ├ data/           Edit(되돌리기 1건) · 잠금 2개 · DiaryRepository · BinderRepo
   ├ data/media/     해시 이름 그림 저장소 · sweep
   ├ data/backup/    내보내기(VACUUM INTO / 구형 체크포인트) · 복원(옆에 두고 바꾸기) · 시작 때 마무리 · 자동 백업
   ├ data/calendar/  구글 일정 읽기 (②)
   ├ data/sticker/   스티커 서랍 · ML Kit 피사체 분리 (⑬)
   ├ data/template/  내 템플릿 · 그림/PDF 가져오기 (⑭)
   ├ ink/InkCompat.kt  ← androidx.ink를 부르는 유일한 파일
   └ ui/  shelf(책장) · binder(넘김·색인 탭·목차) · page(속지·펜·올가미) · widgets · drawer(스티커) · settings(백업)
```

## ✅ 이번에 실제로 확인한 것

`./gradlew :core:test` → **35개 모두 통과** (이 컨테이너의 진짜 SQLite 3.47로 실행)

| 테스트 | 확인 목록 |
|---|---|
| v1→v9 이전 결과 = 새 설치 v9 모양 (Room 검사 규칙 그대로: 열·형·NOT NULL·기본 키·기본값·인덱스) | #276 "v1→v9 한 번에" |
| v1~v9 어느 버전에서 시작해도 v9 도착 | 46 |
| v4 형광펜 획 → 아래층 | 21 |
| v5 속지 행 없는 획·자유 요소 → '이전 속지' 정확히 2개(+기존 1), `lastScale=1`, 이월 대기(`''`)로는 안 생김, 기존 속지 뷰포트·버전 그대로 | 38′ · 41 |
| v6→v7 위젯 `photo=null`, `cropZoom=1` | 60 |
| v7에 이미 `angle` 열 + 30° → v8에서 30° 그대로 | 73′ |
| v8→v9 기존 속지 `art=null`, 모습·뷰포트·버전 그대로 | 82 |
| 변경 번호: 위젯만 옮겨도 올라감, 새 설치에도 트리거 | 51 |
| 월에 걸친 주는 목요일 달에만, 첫 달 앞 주 포함, 모든 주 딱 한 번 | 33 · 39 |
| 끼운 데일리는 그 주 위클리 바로 뒤 | 34 |
| 오늘 탭 규칙 (데일리 없으면 위클리 + "끼우기", 기간 밖 쪽지) | 36 |
| A·B 사이 C 넣기 → A·C·B / 날짜 속지 앞 = 앞 묶음 맨 끝 / 맨 앞·맨 뒤 고정 | 83 · 84 · 85 |
| 같은 자리에 60번 넣기 → 다시 번호 매기기 뒤에도 순서 그대로 | 86 |
| 앞 속지가 기간 밖 → 자유 속지는 맨 뒤로 (사라지지 않음) | 79 |
| 회전한 위젯 로컬↔속지 좌표 왕복 | 25 · 29 |
| 획 저장 형식: 모든 입력 필드 보존, 옮겨도 좌표만 바뀜 | #227 |
| 형광펜 색 바꾸기 → 투명도 유지 | 23 |
| zip 항목 `../`·절대 경로 거부, 손상·다른 파일·새 버전 백업 판정 | 44 · 45 |
| 자동 백업 최근 3개 (`before-restore`는 남김), 바뀐 게 없으면 건너뜀 | 48 |
| sweep: 쓰는 해시·하루 유예·주인 없는 tmp만 1시간 뒤 | 70 · 71 · 73-1 |

## ⚠ 확인하지 못한 것 (B 첫 빌드에서 볼 것)

**`:app` 모듈은 컴파일해 보지 못했어요.** 이 작업 환경에서 구글 Maven(`dl.google.com`)이 막혀 Android SDK·Room·Compose를 받을 수 없었어요.
대신 Kotlin 컴파일러로 문법 검사만 돌려 **문법 오류는 없음**을 확인했어요. 첫 Gradle 동기화에서 오류가 나면 아래 순서로 보면 빨라요.

1. **`ink/InkCompat.kt`** — androidx.ink가 알파라 버전마다 이름이 달라요 (`StockBrushes.pressurePenLatest` ↔ `pressurePen()`, `addOrThrow` ↔ `add`, `Stroke(brush, batch)` 인자 형). ink 호출은 이 파일에만 있어요.
2. **Room 기본값** — 엔티티의 `@ColumnInfo(defaultValue = "'DAILY'")`처럼 글자 기본값에 작은따옴표를 넣었어요. Room이 다르게 원하면 `MigrationInstrumentedTest`가 바로 알려 줘요 (core `Schema.FRESH_V10`도 같이 맞추기).
3. **라이브러리 버전** — `gradle/libs.versions.toml` 한곳에 모았어요. Studio가 올리라고 하면 올려도 돼요 (ink만 1번 확인).

## 🔧 다시 쓴 부분 (원본 초안을 읽지 못해서)

셋톡 커넥터는 **최근 100개 글(#185~#285)**만 읽을 수 있어요. 그래서 그 전에 올라온 **①종이+손글씨 · ②일정 위젯 · ③요소 배치 · ⑤위젯 5종 원본 코드와 DB v1~v4**는 볼 수 없었고, 이후 글(⑨~⑭·리뷰)에 나온 이름·규칙(`StrokeEntity`·`ownerId`·`widgetsSeeded`·`PageEntity(id, date, background, lastScale…)`·`applyEdit`·`Edit` 등)에 맞춰 새로 썼어요.
원본과 다른 점이 있으면 알려 주세요. 가정한 것:

- DB v1~v4 단계: v2 위젯·`ownerId` / v3 위젯 기울기·겹침·잠금 + 자유 요소 / v4 속지 뷰포트·`widgetsSeeded` (설치된 적이 없어서 사용자 데이터 영향은 없어요 #243)
- 위젯 칸: A5에 **4열 × 6행**, 바깥 여백 8mm. 위젯 내용(할 일 체크·습관·뽀모도로)은 `payload` JSON
- 먼슬리·데일리 기본 위젯용 `MONTH_CAL`·`DAY_TIMELINE` 종류를 더했어요 (④-4 `CalShape`)
- 획 저장은 ink 내부 형식 대신 **우리 형식(InputCodec)** — 알파 라이브러리가 바뀌어도 필기가 안 깨지게
- 기본 템플릿은 무지/줄/모눈을 따로 나눠 **9종**

## ✂ 이번 범위에서 줄인 것

- 지우개는 **획 단위** (부분 지우개·쪼개기는 B 이후)
- 할 일 **이월**(`pageId = ''` 대기) 기능은 넣지 않았어요 (마이그레이션은 이월 대기 획을 그대로 보존해요)
- 스티커는 **톡 = 속지 가운데 25mm** (끌어 놓기는 다음에), 크기·회전은 길게 누르기 메뉴
- 사진 맞추기는 대화상자에서 두 손가락으로
- 손글씨 검색(D) · 캘린더 쓰기 · 홈 화면 위젯 · 동기화(E) · 설정 화면 항목은 아직 없어요 (#276 로드맵 그대로)

## 다음: B 첫 빌드

1. Gradle 동기화 → 오류는 위 ⚠ 순서로
2. `MigrationInstrumentedTest` 녹색 확인 → **A 통과 기준 완료** (컴파일 + 마이그레이션 테스트)
3. S펜 실기기: 펜 지연·넘김 속도 측정, 재시작 뒤 필기 보존, 위젯 옮기면 글씨 따라옴 (#276 B 기준)
4. 쌓인 확인 목록(87개) 중 기기에서만 볼 수 있는 것부터
