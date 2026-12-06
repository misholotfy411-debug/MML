// MML Downloader — Android
// مع كل تحديث: زوّد versionCode و versionName → GitHub Actions يبني ويرفع APK جديد،
// والتطبيق عند كل الفريق بيلاقيه لوحده.
plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// مكان التحديثات: GitHub Releases بتاع نفس الريبو (GitHub Actions بيبعته أوتوماتيك)
val updateRepo: String = (project.findProperty("updateRepo") as String?)
    ?: System.getenv("GITHUB_REPOSITORY") ?: ""

android {
    namespace = "com.mml.downloader"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.mml.downloader"
        minSdk = 29          // أندرويد 10 وأحدث
        targetSdk = 35
        versionCode = 1
        versionName = "1.0.0"
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
        buildConfigField("String", "UPDATE_REPO", "\"$updateRepo\"")
    }

    buildFeatures { buildConfig = true }

    // التوقيع: نفس المفتاح دايماً عشان التحديثات تتثبت فوق النسخة القديمة
    signingConfigs {
        create("release") {
            val ks = System.getenv("MML_KEYSTORE_PATH")
            if (ks != null && file(ks).exists()) {
                storeFile = file(ks)
                storePassword = System.getenv("MML_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("MML_KEY_ALIAS") ?: "mml"
                keyPassword = System.getenv("MML_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            val rel = signingConfigs.getByName("release")
            signingConfig = if (rel.storeFile != null) rel else signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }

    // مكتبة yt-dlp محتاجة ملفاتها الأصلية تتفك على الجهاز
    packaging { jniLibs { useLegacyPackaging = true } }
}

dependencies {
    // yt-dlp + Python + FFmpeg جاهزين لأندرويد (و yt-dlp بيتحدّث من جوه التطبيق)
    implementation("io.github.junkfood02.youtubedl-android:library:0.17.+")
    implementation("io.github.junkfood02.youtubedl-android:ffmpeg:0.17.+")
    implementation("androidx.core:core-ktx:1.13.1")
}
