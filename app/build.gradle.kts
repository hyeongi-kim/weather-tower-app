import java.io.File

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// 서명 키스토어: 로컬은 ~/.android/debug.keystore(기본), CI(GitHub Actions)는 Secret에서 복원한
// 키스토어 경로를 WEATHERTOWER_KEYSTORE_FILE 환경변수로 넘긴다.
// v2.1까지의 APK와 같은 인증서(SHA-256 2d1b4d4b…108874e)로 서명해야 덮어쓰기 설치가 된다.
val envKeystorePath: String? = System.getenv("WEATHERTOWER_KEYSTORE_FILE")?.takeIf { it.isNotBlank() }
val signingKeystore: File? = if (envKeystorePath != null) {
    val file = File(envKeystorePath)
    if (!file.exists()) throw GradleException("WEATHERTOWER_KEYSTORE_FILE not found: $envKeystorePath")
    file
} else {
    File(System.getProperty("user.home"), ".android/debug.keystore").takeIf { it.exists() }
}

android {
    namespace = "com.weathertower.app"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.weathertower.app"
        minSdk = 26
        targetSdk = 34
        versionCode = 5
        versionName = "2.3"
    }

    signingConfigs {
        if (signingKeystore != null) {
            getByName("debug") {
                storeFile = signingKeystore
                storePassword = System.getenv("WEATHERTOWER_KEYSTORE_PASSWORD") ?: "android"
                keyAlias = System.getenv("WEATHERTOWER_KEY_ALIAS") ?: "androiddebugkey"
                keyPassword = System.getenv("WEATHERTOWER_KEY_PASSWORD") ?: "android"
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        viewBinding = false
        buildConfig = true
    }

    testOptions {
        unitTests {
            isReturnDefaultValues = true
        }
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.12.0")
    implementation("androidx.work:work-runtime:2.9.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
