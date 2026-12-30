// Просмотрщик рига на компьютере: запускает тот же FoxRig.kt, что и приложение,
// и рисует кадры в PNG, чтобы проверять анимацию без телефона.
plugins {
    kotlin("jvm") version "2.0.21"
    application
}
repositories { mavenCentral() }
sourceSets["main"].kotlin.srcDirs("src/main/kotlin", "../../app/src/main/java/com/teamcargo/pomogayka/rig")
application { mainClass.set("PreviewKt"); applicationDefaultJvmArgs = listOf("--add-opens=java.base/java.lang=ALL-UNNAMED") }
