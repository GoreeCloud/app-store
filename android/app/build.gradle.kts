plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}
// Made by tools/make_preview_catalog.py. New keys every time, never committed.
val previewCatalog = "build/preview-catalog"
android {
    namespace = "com.goreecloud.appstore"
    compileSdk { version = release(37) { minorApiLevel = 1 } }
    defaultConfig {
        applicationId = "com.goreecloud.appstore"
        minSdk = 31
        targetSdk = 37
        versionCode = 2
        versionName = "0.1.0-dev.2"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    buildTypes {
        debug {
            // A separate app, so a test key can never stand in the way of the real one.
            applicationIdSuffix = ".preview"
        }
    }
    buildFeatures { compose = true }
    compileOptions {
        // The catalog check uses functions that Android 12 does not have.
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    sourceSets { getByName("main") { assets.directories += previewCatalog } }
    packaging {
        resources.excludes += setOf("META-INF/versions/**", "META-INF/DEPENDENCIES", "META-INF/LICENSE*", "META-INF/NOTICE*", "META-INF/INDEX.LIST")
    }
    // Leaves out the encrypted dependency list that only Google can read.
    dependenciesInfo { includeInApk = false; includeInBundle = false }
}
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
val catalogRoot = layout.projectDirectory.file("$previewCatalog/catalog/trusted-root.json").asFile
tasks.named("preBuild") {
    val root = catalogRoot
    doFirst { check(root.isFile) { "Run tools/make_preview_catalog.py first. See android/README.md." } }
}
dependencies {
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.1.5")
    implementation(project(":trust"))
    implementation(project(":install"))
    implementation("com.goreecloud.ui:gc-ui-compose:1.3.0")
    implementation("androidx.activity:activity-compose:1.13.0")
    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test:core:1.7.0")
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    androidTestImplementation("androidx.compose.ui:ui-test-junit4:1.13.0")
    debugImplementation("androidx.compose.ui:ui-test-manifest:1.13.0")
}
