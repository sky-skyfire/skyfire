pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "skyfire"
include(":app")
include(":core")
include(":cloud-engine")
include(":ui-kit")
// 乐谱核心格式转换模块（com.skysheet）独立维护：submodule → ../../sky-sheet-kit-kotlin
includeBuild("libs/sky-sheet-kit-kotlin")
