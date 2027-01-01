plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}
val build = System.getenv("GITHUB_RUN_NUMBER")?.toInt() ?: 1
val keystore = rootProject.file("release.keystore")
android {
    namespace = "com.capsul.app"
    compileSdk = 36
    defaultConfig {
        applicationId = "com.capsul.app"
        minSdk = 36
        targetSdk = 36
        versionCode = build
        versionName = "0.$build"
        buildConfigField("String", "REPO", "\"${System.getenv("GITHUB_REPOSITORY") ?: ""}\"")
    }
    buildFeatures { buildConfig = true }
    // Same key on every build, so updates install over the old version
    if (keystore.exists()) {
        signingConfigs.getByName("debug") {
            storeFile = keystore
            storePassword = "capsul-key"
            keyAlias = "capsul"
            keyPassword = "capsul-key"
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            signingConfig = signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
kotlin { jvmToolchain(17) }
dependencies {
    implementation("androidx.core:core-ktx:1.17.0")
    implementation("com.google.android.material:material:1.13.0")
}
