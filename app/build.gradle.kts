plugins { id("com.android.application"); id("org.jetbrains.kotlin.android") }

android {
    namespace = "com.teamcargo.pomogayka"
    compileSdk = 34
    defaultConfig { applicationId = "com.teamcargo.pomogayka"; minSdk = 26; targetSdk = 28; versionCode = 1; versionName = "0.1-test" }
    // Ставить надо release: отладочную сборку Android исполняет в разы медленнее, и анимация подлагивает. Подпись — та же отладочная: в магазин программа не идёт.
    buildTypes { release { isMinifyEnabled = true; signingConfig = signingConfigs.getByName("debug"); proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro") } }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17"; freeCompilerArgs += listOf("-Xno-param-assertions", "-Xno-call-assertions", "-Xno-receiver-assertions") }
    lint { checkReleaseBuilds = false }
}
