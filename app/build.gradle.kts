plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.bee.barbarosreis"
    compileSdk = 36
    // Yerel kütüphanelerin hata ayıklama bilgisi silinsin (Valhalla 133 MB -> ~8 MB)
    System.getenv("ANDROID_NDK_LATEST_HOME")?.let {
        ndkPath = it
        ndkVersion = File(it).name
    }

    defaultConfig {
        applicationId = "com.bee.barbarosreis"
        minSdk = 26
        targetSdk = 35
        versionCode = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()
        versionName = "0.12.${System.getenv("GITHUB_RUN_NUMBER") ?: "0"}"
        // Redmi Note 13 Pro+ ve tabletler 64 bit ARM; APK küçük kalsın
        ndk { abiFilters += listOf("arm64-v8a") }
    }

    // İmza anahtarı depoda DEĞİL: GitHub gizlilerinden (BR_IMZA_ANAHTARI, BR_IMZA_PAROLASI)
    // apk.yml dosyaya yazar ve yolunu BR_IMZA_DOSYASI ile verir. Yoksa (dal denetimi,
    // yerel derleme) Android'in kendi deneme anahtarı kullanılır; o APK telefondakinin
    // üstüne kurulmaz, yalnızca denetim içindir.
    val imzaDosyasi = System.getenv("BR_IMZA_DOSYASI")?.takeIf { it.isNotBlank() }?.let { file(it) }
    val imzaParolasi = System.getenv("BR_IMZA_PAROLASI")?.takeIf { it.isNotBlank() }
    val sabitImzaVar = imzaDosyasi != null && imzaDosyasi.exists() && imzaParolasi != null

    signingConfigs {
        // Sabit anahtar: her yeni APK eskisinin üstüne kurulabilsin diye.
        if (sabitImzaVar) {
            create("sabit") {
                storeFile = imzaDosyasi
                storePassword = imzaParolasi
                keyAlias = System.getenv("BR_IMZA_TAKMA_ADI")?.takeIf { it.isNotBlank() } ?: "barbaros"
                keyPassword = imzaParolasi
            }
        }
    }

    buildTypes {
        debug {
            if (sabitImzaVar) signingConfig = signingConfigs.getByName("sabit")
        }
        release {
            isMinifyEnabled = false
            if (sabitImzaVar) signingConfig = signingConfigs.getByName("sabit")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { viewBinding = true }
    testOptions { unitTests.isReturnDefaultValues = true }
    // Kayıtlı komut sesleri sıkıştırılmadan paketlensin (assets.openFd ile okunur)
    androidResources { noCompress += "ogg" }
    packaging {
        // MapLibre ve Valhalla aynı C++ kütüphanesini getirebilir
        jniLibs { pickFirsts += "**/libc++_shared.so" }
    }
}

kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}

dependencies {
    // Telefon içi rota motoru (Valhalla 3.9)
    implementation("io.github.rallista:valhalla-mobile:0.6.6")
    // 0.6.6 yapılandırma türlerini derleme yoluna koymuyor; elle ekleniyor
    implementation("io.github.rallista:valhalla-models-config:0.6.0")
    implementation("io.github.rallista:valhalla-models:0.6.0")
    implementation("org.maplibre.gl:android-sdk:11.8.8")
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.activity:activity-ktx:1.9.3")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.constraintlayout:constraintlayout:2.2.0")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}

// Deneme çıktısı ve hata ayrıntısı derleme kaydında görünsün
tasks.withType<Test>().configureEach {
    testLogging {
        events("failed")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
        showStandardStreams = true
    }
}
