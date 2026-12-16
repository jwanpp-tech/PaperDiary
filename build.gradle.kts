// 플러그인은 루트에서 버전과 함께 한 번만 선언해요 (apply false = 여기선 켜지 않고 클래스만 올림).
// 그래야 :app·:core가 같은 Kotlin 플러그인을 한 클래스로더에서 나눠 써요.
//  - #297 "already on the classpath with an unknown version": 루트에 Kotlin 플러그인 일부만 있고 kotlin.android가 없을 때 남
//  - "Kotlin Gradle plugin was loaded multiple times": 루트에 하나도 없고 서브프로젝트가 따로 불러올 때 남
// AGP도 여기 있어야 kotlin.android가 같은 클래스로더에서 AGP를 찾아요.
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.ksp) apply false
}
