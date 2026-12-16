pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
val coreOnly = providers.gradleProperty("coreOnly").orNull == "true"
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        if (!coreOnly) google()
        mavenCentral()
    }
}
rootProject.name = "PaperDiary"

include(":core")
// 이 컨테이너처럼 구글 저장소가 막힌 곳에서는 -PcoreOnly=true 로 :core만 빌드·테스트해요
if (!coreOnly) include(":app")
