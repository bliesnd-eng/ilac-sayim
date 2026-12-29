plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val ksFile: String? = findProperty("ksFile") as String?
val ksPass: String? = findProperty("ksPass") as String?
val vCode: Int = ((findProperty("vCode") as String?) ?: "1").toInt()

android {
    namespace = "tr.ilacsayim"
    compileSdk = 36

    defaultConfig {
        applicationId = "tr.ilacsayim"
        minSdk = 24
        targetSdk = 35
        versionCode = vCode
        versionName = "1.$vCode"
    }

    // site: siteden indirilen APK (GitHub'dan güncellenir). play: Google Play sürümü.
    flavorDimensions += "kanal"
    productFlavors {
        create("site") {
            dimension = "kanal"
            buildConfigField("String", "KANAL", "\"site\"")
        }
        create("play") {
            dimension = "kanal"
            // Google Play 31 Ağustos 2026'dan beri yeni uygulamalarda API 36 istiyor
            targetSdk = 36
            buildConfigField("String", "KANAL", "\"play\"")
        }
    }

    signingConfigs {
        if (ksFile != null) {
            create("rel") {
                storeFile = file(ksFile)
                storePassword = ksPass
                keyAlias = "ilac"
                keyPassword = ksPass
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = if (ksFile != null) signingConfigs.getByName("rel") else signingConfigs.getByName("debug")
        }
    }
    buildFeatures { buildConfig = true }
    testOptions { unitTests.isIncludeAndroidResources = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    val cam = "1.4.1"
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.activity:activity-ktx:1.9.3")
    implementation("androidx.webkit:webkit:1.12.1")
    implementation("androidx.camera:camera-core:$cam")
    implementation("androidx.camera:camera-camera2:$cam")
    implementation("androidx.camera:camera-lifecycle:$cam")
    implementation("androidx.camera:camera-view:$cam")
    implementation("androidx.camera:camera-mlkit-vision:$cam")
    implementation("com.google.mlkit:barcode-scanning:17.3.0")
    // Ters renkli (siyah zemin) karekodlar için ikinci okuyucu
    implementation("io.github.zxing-cpp:android:2.3.0")
    implementation("com.google.android.gms:play-services-auth-blockstore:16.4.0")
    // Yalnızca mağaza sürümünde: Google Play aboneliği (src/play Odeme.kt)
    "playImplementation"("com.android.billingclient:billing:9.2.1")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.15.1")
}
