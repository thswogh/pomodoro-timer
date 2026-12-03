import java.util.Properties

plugins {
    id("com.android.application") // AGP 9: Kotlin 내장
    id("org.jetbrains.kotlin.plugin.compose")
}

// 릴리스 서명 정보는 저장소에 올리지 않는다.
// local.properties 또는 환경 변수(CI 시크릿)로 받는다.
val localProps = Properties().apply {
    val f = rootProject.file("local.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
fun secret(name: String): String? = localProps.getProperty(name) ?: System.getenv(name)

android {
    namespace = "com.pomodoro.timer"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.pomodoro.timer"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "1.0.0"
    }

    signingConfigs {
        create("release") {
            secret("POMO_STORE_FILE")?.let { path ->
                storeFile = file(path)
                storePassword = secret("POMO_STORE_PASSWORD")
                keyAlias = secret("POMO_KEY_ALIAS")
                keyPassword = secret("POMO_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            if (secret("POMO_STORE_FILE") != null) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.19.1")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.lifecycle:lifecycle-process:2.11.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.0")
    implementation(platform("androidx.compose:compose-bom:2026.09.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
}
