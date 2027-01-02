import java.util.Base64

plugins { id("com.android.application"); id("org.jetbrains.kotlin.android") }

android {
    namespace = "com.teamcargo.pomogayka"
    compileSdk = 34
    defaultConfig { applicationId = "com.teamcargo.pomogayka"; minSdk = 26; targetSdk = 28; versionCode = (System.getenv("APP_BUILD") ?: "1").toInt(); versionName = System.getenv("APP_BUILD")?.let { "1.0.$it" } ?: "0.1-test" }
    // Постоянная подпись: с ней новая версия ставится поверх старой. Ключ лежит в секрете репозитория ANDROID_KEY («пароль:файл в base64»), в коде его нет.
    val key = System.getenv("ANDROID_KEY")?.trim()?.takeIf { ":" in it }
    if (key != null) signingConfigs.create("own") {
        storeFile = layout.buildDirectory.file("own.p12").get().asFile.apply { parentFile.mkdirs(); writeBytes(Base64.getMimeDecoder().decode(key.substringAfter(':'))) }
        storeType = "PKCS12"; storePassword = key.substringBefore(':'); keyAlias = "pomogayka"; keyPassword = storePassword
    }
    // Ставить надо release: отладочную сборку Android исполняет в разы медленнее, и анимация подлагивает. Нет своего ключа — подпись отладочная.
    buildTypes { release { isMinifyEnabled = true; signingConfig = signingConfigs.getByName(if (key != null) "own" else "debug"); proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro") } }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17"; freeCompilerArgs += listOf("-Xno-param-assertions", "-Xno-call-assertions", "-Xno-receiver-assertions") }
    lint { checkReleaseBuilds = false }
}
