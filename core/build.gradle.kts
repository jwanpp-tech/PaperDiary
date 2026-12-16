// 안드로이드에 기대지 않는 순수 Kotlin 규칙 모음: 바인더 순서, 좌표, 획 저장 형식, DB 이전 SQL, 백업 목록.
// 휴대폰 없이 `./gradlew :core:test` 로 바로 검증돼요.
plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

dependencies {
    implementation(libs.serialization.json)
    testImplementation(libs.junit)
    testImplementation(libs.sqlite.jdbc)
}
