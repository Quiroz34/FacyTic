plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.dagger.hilt.android")
    id("com.google.devtools.ksp")
}

android {
    namespace = "com.tiketefactura"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.tiketefactura.v2"
        minSdk = 24
        targetSdk = 36
        versionCode = providers.gradleProperty("VERSION_CODE").orNull?.toIntOrNull() ?: 17
        versionName = providers.gradleProperty("VERSION_NAME").orNull ?: "1.6.0"

        val revenueCatKey = providers.gradleProperty("REVENUECAT_GOOGLE_API_KEY").orNull.orEmpty()
        buildConfigField("String", "REVENUECAT_GOOGLE_API_KEY", "\"${revenueCatKey.replace("\"", "\\\"")}\"")
        val freeTrialDays = providers.gradleProperty("FREE_TRIAL_DAYS").orNull?.toLongOrNull()?.coerceIn(1L, 7L) ?: 7L
        buildConfigField("long", "FREE_TRIAL_DAYS", "${freeTrialDays}L")

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    val uploadStoreFile = providers.gradleProperty("UPLOAD_STORE_FILE").orNull
    val uploadStorePassword = providers.gradleProperty("UPLOAD_STORE_PASSWORD").orNull
    val uploadKeyAlias = providers.gradleProperty("UPLOAD_KEY_ALIAS").orNull
    val uploadKeyPassword = providers.gradleProperty("UPLOAD_KEY_PASSWORD").orNull
    signingConfigs {
        if (listOf(uploadStoreFile, uploadStorePassword, uploadKeyAlias, uploadKeyPassword).all { !it.isNullOrBlank() }) {
            create("upload") {
                storeFile = file(uploadStoreFile!!)
                storePassword = uploadStorePassword
                keyAlias = uploadKeyAlias
                keyPassword = uploadKeyPassword
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("upload")
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    compileOptions {
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.1.2")
    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.test.espresso:espresso-core:3.7.0")
    androidTestImplementation(platform("androidx.compose:compose-bom:2024.10.00"))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")

    val nav_version = "2.8.3"
    val room_version = "2.6.1"
    val hilt_version = "2.51.1"

    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.6")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.6")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation(platform("androidx.compose:compose-bom:2024.10.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.navigation:navigation-compose:$nav_version")
    implementation("androidx.compose.material:material-icons-extended")

    // Hilt
    implementation("com.google.dagger:hilt-android:$hilt_version")
    ksp("com.google.dagger:hilt-compiler:$hilt_version")
    implementation("androidx.hilt:hilt-navigation-compose:1.2.0")

    // Room
    implementation("androidx.room:room-runtime:$room_version")
    implementation("androidx.room:room-ktx:$room_version")
    ksp("androidx.room:room-compiler:$room_version")

    // Coroutines
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    // Charts & Animations
    implementation("com.github.PhilJay:MPAndroidChart:v3.1.0")
    
    // Image Loading
    implementation("io.coil-kt:coil-compose:2.7.0")
    
    // Barcode Scanning (Placeholder for now, but ready for future)
    implementation("com.google.mlkit:barcode-scanning:17.3.0")
    implementation("com.google.android.gms:play-services-code-scanner:16.1.0")

    // Tareas periódicas para respaldos locales y alertas de inventario
    implementation("androidx.work:work-runtime-ktx:2.12.0")

    // Solicitud de reseña integrada de Google Play
    implementation("com.google.android.play:review:2.0.2")
    implementation("com.google.android.play:review-ktx:2.0.2")

    // Suscripciones de Google Play administradas por RevenueCat
    implementation("com.revenuecat.purchases:purchases:10.15.1")
    implementation("com.revenuecat.purchases:purchases-ui:10.15.1")
}
