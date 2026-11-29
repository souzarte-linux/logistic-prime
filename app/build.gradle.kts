import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

val localProperties = Properties().apply {
    val localFile = rootProject.file("local.properties")
    if (localFile.exists()) {
        localFile.inputStream().use { load(it) }
    }
}

fun resolveConfigValue(key: String): String? =
    project.findProperty(key)?.toString()?.takeIf { it.isNotBlank() }
        ?: System.getenv(key)?.takeIf { it.isNotBlank() }
        ?: localProperties.getProperty(key)?.takeIf { it.isNotBlank() }

val resolvedSupabaseUrl = resolveConfigValue("SUPABASE_URL")
val resolvedSupabaseAnonKey = resolveConfigValue("SUPABASE_ANON_KEY")
val hasRealSupabaseConfig = resolvedSupabaseUrl != null && resolvedSupabaseAnonKey != null

if (!hasRealSupabaseConfig) {
    logger.warn(
        "AVISO: SUPABASE_URL e/ou SUPABASE_ANON_KEY não configurados. " +
            "Usando placeholder; o app não vai conectar ao Supabase."
    )
}

val supabaseUrl = resolvedSupabaseUrl ?: "https://placeholder.invalid"
val supabaseAnonKey = resolvedSupabaseAnonKey ?: ""

val verifyReleaseSupabaseConfig by tasks.registering {
    doLast {
        if (!hasRealSupabaseConfig) {
            throw GradleException(
                "Build de release bloqueado: SUPABASE_URL e SUPABASE_ANON_KEY devem ser " +
                    "configurados via propriedade Gradle, variável de ambiente ou local.properties."
            )
        }
    }
}

gradle.taskGraph.whenReady {
    val isReleaseArtifactBuild = allTasks.any {
        it.name == "assembleRelease" || it.name == "bundleRelease"
    }
    if (isReleaseArtifactBuild && !hasRealSupabaseConfig) {
        throw GradleException(
            "Build de release bloqueado: SUPABASE_URL e SUPABASE_ANON_KEY devem ser " +
                "configurados via propriedade Gradle, variável de ambiente ou local.properties."
        )
    }
}

android {
    namespace = "com.fernando.centraldomotorista"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.fernando.centraldomotorista"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        buildConfigField("String", "SUPABASE_URL", "\"$supabaseUrl\"")
        buildConfigField("String", "SUPABASE_ANON_KEY", "\"$supabaseAnonKey\"")
    }

    signingConfigs {
        create("release") {
            val storeFilePath = project.findProperty("RELEASE_STORE_FILE")?.toString()?.takeIf { it.isNotBlank() }
                ?: System.getenv("RELEASE_STORE_FILE")?.takeIf { it.isNotBlank() }
            if (!storeFilePath.isNullOrBlank() && file(storeFilePath).exists()) {
                storeFile = file(storeFilePath)
                storePassword = project.findProperty("RELEASE_STORE_PASSWORD")?.toString()?.takeIf { it.isNotBlank() }
                    ?: System.getenv("RELEASE_STORE_PASSWORD")?.takeIf { it.isNotBlank() }
                keyAlias = project.findProperty("RELEASE_KEY_ALIAS")?.toString()?.takeIf { it.isNotBlank() }
                    ?: System.getenv("RELEASE_KEY_ALIAS")?.takeIf { it.isNotBlank() }
                keyPassword = project.findProperty("RELEASE_KEY_PASSWORD")?.toString()?.takeIf { it.isNotBlank() }
                    ?: System.getenv("RELEASE_KEY_PASSWORD")?.takeIf { it.isNotBlank() }
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            val releaseSigning = signingConfigs.getByName("release")
            if (releaseSigning.storeFile != null && releaseSigning.storeFile!!.exists()) {
                signingConfig = releaseSigning
            }
        }
        debug {
            isMinifyEnabled = false
            isDebuggable = true
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    packaging {
        resources {
            excludes += setOf(
                "/META-INF/{AL2.0,LGPL2.1}",
                "/META-INF/INDEX.LIST",
                "/META-INF/io.netty.versions.properties",
                "/META-INF/DEPENDENCIES"
            )
        }
    }
    sourceSets {
        getByName("main").assets.srcDirs(files("$projectDir/schemas"))
        getByName("test").assets.srcDirs(files("$projectDir/schemas"))
        getByName("androidTest").assets.srcDirs(files("$projectDir/schemas"))
    }
    testOptions {
        unitTests.isReturnDefaultValues = true
        unitTests.isIncludeAndroidResources = true
        unitTests.all {
            it.systemProperty("user.language", "pt")
            it.systemProperty("user.country", "BR")
        }
    }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    // Jetpack Compose BOM + Material 3 + Extended Icons
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.core.ktx)
    
    // Navigation Compose
    implementation(libs.androidx.navigation.compose)

    // Jetpack DataStore Preferences & Biometrics
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.biometric)

    // Google Sign-In (Credential Manager API) & Location
    implementation(libs.play.services.auth)
    implementation(libs.play.services.location)
    implementation(libs.androidx.credentials)
    implementation(libs.androidx.credentials.play.services.auth)
    implementation(libs.google.googleid)

    // Supabase Kotlin & Ktor Engine
    implementation(platform(libs.supabase.bom))
    implementation(libs.supabase.auth)
    implementation(libs.ktor.client.android)

    // Cliente HTTP (Retrofit + Converter Gson + OkHttp Logging)
    implementation(libs.retrofit)
    implementation(libs.retrofit.converter.gson)
    implementation(libs.okhttp.logging)

    // Coroutines
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.coroutines.play.services)

    // ViewModel & Lifecycle Runtime Compose
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)

    // CameraX & ML Kit Barcode & Text Recognition
    implementation(libs.androidx.camera.core)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.view)
    implementation(libs.mlkit.barcode.scanning)
    implementation(libs.mlkit.text.recognition)

    // OpenStreetMap (osmdroid)
    implementation(libs.osmdroid.android)

    // Hilt
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.androidx.hilt.navigation.compose)
    implementation(libs.androidx.hilt.work)
    ksp(libs.androidx.hilt.compiler)

    // Room
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    testImplementation(libs.androidx.room.testing)

    // WorkManager
    implementation(libs.androidx.work.runtime.ktx)
    testImplementation(libs.androidx.work.testing)

    // Testing
    testImplementation(libs.junit)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.androidx.test.core.ktx)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.turbine)
    testImplementation(libs.robolectric)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}
