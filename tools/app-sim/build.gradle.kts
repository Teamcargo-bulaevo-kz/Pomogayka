import java.nio.file.Files
// Весь код телефона — на компьютере: настоящий Android из Robolectric, без эмулятора.
// Проживает часы жизни питомца за минуты и снимает экраны приложения.  gradle test
plugins { kotlin("jvm") version "2.0.21" }
repositories { mavenCentral() }
val genR = layout.buildDirectory.dir("r")
val makeR by tasks.registering {
    val res = file("../../app/src/main/res"); val out = genR; inputs.dir(res); outputs.dir(out)
    doLast {
        val s = StringBuilder("package com.teamcargo.pomogayka;\npublic final class R {\n"); var n = 0
        for (d in res.listFiles()!!.filter { !it.name.startsWith("values") }.groupBy { it.name.substringBefore('-') }) {
            s.append("  public static final class ${d.key} {\n"); d.value.flatMap { it.listFiles()!!.toList() }.map { it.name.substringBefore('.') }.distinct().sorted().forEach { s.append("    public static final int $it = ${0x7f010000 + n++};\n") }; s.append("  }\n") }
        File(out.get().asFile, "com/teamcargo/pomogayka/R.java").apply { parentFile.mkdirs() }.writeText("$s}\n")
    }
}
sourceSets["main"].java.srcDir(genR); sourceSets["main"].kotlin.srcDirs("../../app/src/main/java")
tasks.named("compileKotlin") { dependsOn(makeR) }; tasks.named("compileJava") { dependsOn(makeR) }
kotlin { jvmToolchain(21) }
val framework by configurations.creating { isTransitive = false }
// Robolectric спрашивает и самый новый Android, хотя проверки идут на 14-м: даём тот же файл под обоими именами.
val fetch by tasks.registering(Copy::class) { from(framework); into(layout.buildDirectory.dir("android")); doLast { val d = destinationDir; File(d, "android-all-15-robolectric-12650502.jar").let { if (!it.exists()) Files.createSymbolicLink(it.toPath(), File(d, "android-all-14-robolectric-10818077.jar").toPath()) } } }
dependencies {
    framework("org.robolectric:android-all:14-robolectric-10818077")
    val android = "org.robolectric:android-all:14-robolectric-10818077"
    compileOnly(android); testImplementation(android)
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.14.1") { exclude(group = "androidx.test"); exclude(group = "androidx.test.espresso") }
}
tasks.test {
    dependsOn(fetch); systemProperty("robolectric.offline", "true"); systemProperty("robolectric.usePreinstrumentedJars", "false"); systemProperty("robolectric.dependency.dir", layout.buildDirectory.dir("android").get().asFile.path)
    maxHeapSize = "2g"; maxParallelForks = 4; setForkEvery(1); testLogging { showStandardStreams = true; exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
    outputs.upToDateWhen { false }
    for (k in listOf("hours", "out", "pet", "only")) systemProperty("sim.$k", System.getProperty(k) ?: "")
}
