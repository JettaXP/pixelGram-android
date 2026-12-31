import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

val pixelgramTest = providers.gradleProperty("pixelgramTest").orNull == "true"
val googlePush = !pixelgramTest && file("google-services.json").isFile && providers.gradleProperty("googlePush").orNull != "false"
if (googlePush) apply(plugin = "com.google.gms.google-services")

val localProperties = Properties().apply {
    rootProject.file("local.properties").takeIf { it.isFile }?.inputStream()?.use(::load)
}

fun credential(name: String): String? =
    (localProperties.getProperty(name)?.trim()?.takeIf { it.isNotBlank() }
        ?: providers.gradleProperty(name).orNull?.trim()?.takeIf { it.isNotBlank() }
        ?: System.getenv(name)?.trim()?.takeIf { it.isNotBlank() })

val appVersionCode = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 1
val hasReleaseKey = credential("RELEASE_STORE_FILE") != null
val appVersionName = "0.2." + (System.getenv("APP_PATCH")?.toIntOrNull() ?: 0)

android {
    sourceSets.getByName(if (pixelgramTest) "debug" else "testDebug").kotlin.srcDir("src/demo/kotlin")
    sourceSets.getByName("testRelease").kotlin.srcDir("src/demo/kotlin")
    sourceSets.getByName("main") {
        jniLibs.srcDir(rootProject.file("calls-out"))
        kotlin.srcDir(if (googlePush) "src/gms/kotlin" else "src/noPush/kotlin")
    }
    if (googlePush) {
        for (variant in listOf("debug", "release")) {
            sourceSets.getByName(variant).manifest.srcFile("src/gms/AndroidManifest.xml")
        }
    }
    namespace = "com.pixelgram.android"
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }

    defaultConfig {
        applicationId = "com.pixelgram.android"
        manifestPlaceholders["pixelApplication"] = "com.pixelgram.android.PixelApp"
        minSdk = 26
        targetSdk = 37
        versionCode = appVersionCode
        versionName = appVersionName
        buildConfigField("int", "API_ID", (credential("API_ID")?.toIntOrNull() ?: 0).toString())
        buildConfigField("String", "API_HASH", "\"${credential("API_HASH").orEmpty()}\"")
        buildConfigField("String", "LASTFM_KEY", "\"${credential("LASTFM_API_KEY").orEmpty()}\"")
        ndk {
            abiFilters += (providers.gradleProperty("targetAbi").orNull?.split(",")
                ?: listOf("arm64-v8a", "armeabi-v7a", "x86_64"))
        }
    }

    signingConfigs {
        create("release") {
            val store = credential("RELEASE_STORE_FILE")
            if (store != null) {
                storeFile = rootProject.file(store)
                storePassword = credential("RELEASE_STORE_PASSWORD")
                keyAlias = credential("RELEASE_KEY_ALIAS")
                keyPassword = credential("RELEASE_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        debug {
            if (pixelgramTest) {
                applicationIdSuffix = ".demo"
                manifestPlaceholders["pixelApplication"] = "com.pixelgram.android.DemoApp"
            }
            if (hasReleaseKey) signingConfig = signingConfigs.getByName("release")
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = if (hasReleaseKey) {
                signingConfigs.getByName("release")
            } else {
                signingConfigs.getByName("debug")
            }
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
        jniLibs.useLegacyPackaging = false
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.all { test ->
            test.maxHeapSize = "3g"
            providers.gradleProperty("robolectricRepo").orNull?.let { test.systemProperty("robolectric.dependency.repo.url", it) }
            test.jvmArgs(
                "--add-exports=java.base/jdk.internal.access=ALL-UNNAMED",
                "--add-opens=java.base/jdk.internal.access=ALL-UNNAMED",
                "--add-opens=java.base/java.io=ALL-UNNAMED",
                "--add-opens=java.base/java.lang=ALL-UNNAMED",
            )
            test.systemProperty("screens.dir", layout.buildDirectory.dir("screens").get().asFile.absolutePath)
        }
    }
}

androidComponents {
    onVariants { variant ->
        variant.outputs.forEach { output ->
            output.outputFileName.set("pixelgram-$appVersionName-${variant.buildType}.apk")
        }
    }
}

val copyChangelog = tasks.register<Copy>("copyChangelog") {
    from(rootProject.file("CHANGELOG.md"))
    into(layout.projectDirectory.dir("src/main/assets"))
}
tasks.matching { it.name.startsWith("merge") && it.name.endsWith("Assets") }.configureEach { dependsOn(copyChangelog) }
tasks.matching { it.name.startsWith("lint") || it.name.contains("Lint") }.configureEach { dependsOn(copyChangelog) }

dependencies {
    implementation(libs.androidsvg)
    if (googlePush) {
        implementation(platform(libs.firebase.bom))
        implementation(libs.firebase.messaging)
        implementation(libs.androidx.work)
    }
    implementation(project(":tdlib"))
    implementation(files("libs/webrtc.jar"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.exifinterface)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.process)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation("androidx.compose.ui:ui:1.13.0-rc01")
    implementation(libs.markdown)
    implementation(libs.camera.camera2)
    implementation(libs.camera.lifecycle)
    implementation(libs.camera.view)
    implementation(libs.camera.video)
    implementation("androidx.compose.foundation:foundation:1.13.0-rc01")
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons)
    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.androidx.navigation3.ui)
    implementation(libs.androidx.navigationevent.compose)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.coil.compose)
    implementation(libs.qrcodegen)
    implementation(libs.libphonenumber)
    implementation(libs.phonecarrier)
    implementation(libs.media3.exoplayer)
    implementation(libs.media3.transformer)
    implementation(libs.media3.effect)
    implementation(libs.media3.session)
    implementation(libs.media3.ui.compose)
    implementation(libs.lottie.compose)
    implementation(libs.cast.framework)
    implementation(libs.mediarouter)
    implementation(libs.material)
    implementation(libs.emojipicker)
    debugImplementation(libs.androidx.compose.ui.tooling)
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}
