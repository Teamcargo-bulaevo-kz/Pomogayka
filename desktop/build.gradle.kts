// Помогайка для компьютера (Windows, macOS, Linux): тот же риг лисёнка, что в Android-приложении.
plugins {
    kotlin("jvm") version "2.0.21"
    application
}
repositories { mavenCentral() }
sourceSets["main"].kotlin.srcDirs("src/main/kotlin", "../app/src/main/java/com/teamcargo/pomogayka/rig")
sourceSets["main"].resources.srcDirs("../art/fox-kit/parts")
application {
    mainClass.set("DesktopKt")
    applicationName = "Pomogayka"
}
tasks.jar {
    manifest { attributes["Main-Class"] = "DesktopKt" }
    // один файл: всё внутри, запускается двойным щелчком при установленной Java
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
    from(configurations.runtimeClasspath.get().map { if (it.isDirectory) it else zipTree(it) })
    archiveFileName.set("Pomogayka.jar")
}
