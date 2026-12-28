import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}
val keys = Properties().apply {
    rootProject.file("local.properties").takeIf { it.isFile }?.inputStream()?.use { load(it) }
}

android {
    namespace = "com.pixelgram.wear"
    compileSdk = 37
    defaultConfig {
        applicationId = "com.pixelgram.wear"
        buildConfigField("int", "API_ID", (keys.getProperty("API_ID")?.trim()?.toIntOrNull() ?: 0).toString())
        buildConfigField("String", "API_HASH", "\"${keys.getProperty("API_HASH").orEmpty().trim()}\"")
        minSdk = 30
        targetSdk = 37
        versionCode = providers.environmentVariable("WEAR_CODE").orNull?.toInt() ?: 6
        versionName = "0.4.0-preview"
    }
    if (keys.containsKey("RELEASE_STORE_FILE")) {
        val signing = signingConfigs.create("wearRelease") {
            storeFile = rootProject.file(keys.getProperty("RELEASE_STORE_FILE").trim())
            storePassword = keys.getProperty("RELEASE_STORE_PASSWORD").trim()
            keyAlias = keys.getProperty("RELEASE_KEY_ALIAS").trim()
            keyPassword = keys.getProperty("RELEASE_KEY_PASSWORD").trim()
        }
        buildTypes.getByName("release").signingConfig = signing
    }
    buildFeatures { compose = true; buildConfig = true }
    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.all { test ->
            test.maxHeapSize = "1200m"
            test.jvmArgs(
                "--add-exports=java.base/jdk.internal.access=ALL-UNNAMED",
                "--add-opens=java.base/jdk.internal.access=ALL-UNNAMED",
                "--add-opens=java.base/java.io=ALL-UNNAMED",
                "--add-opens=java.base/java.lang=ALL-UNNAMED",
            )
            test.systemProperty("robolectric.dependency.repo.url", "https://repo.maven.apache.org/maven2")
        }
    }
}
dependencies {
    implementation(project(":tdlib"))
    implementation(libs.qrcodegen)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons)
    implementation(libs.coil.compose)
    implementation(libs.media3.exoplayer)
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation("androidx.wear:wear-input:1.2.0")
    implementation("androidx.wear.compose:compose-material3:1.7.2")
    implementation("androidx.wear.compose:compose-foundation:1.7.2")
    implementation("androidx.wear.compose:compose-navigation:1.7.2")
}

// Share the exact phone sign-in artwork without depending on the phone APK.
val syncLoginQr by tasks.registering(Sync::class) {
    from(rootProject.file("app/src/main/java/com/pixelgram/android/ui/components/ExpressiveQrCode.kt"))
    into(layout.buildDirectory.dir("generated/loginQr"))
}
android.sourceSets["main"].kotlin.srcDir("build/generated/loginQr")
tasks.named("preBuild").configure { dependsOn(syncLoginQr) }
