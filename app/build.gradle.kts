plugins { id("com.android.application"); id("org.jetbrains.kotlin.android") }

android {
    namespace = "com.teamcargo.pomogayka"
    compileSdk = 35
    defaultConfig { applicationId = "com.teamcargo.pomogayka"; minSdk = 26; targetSdk = 28; versionCode = 1; versionName = "0.1-test" }
    buildTypes { release { isMinifyEnabled = true; proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro") } }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
}
