plugins {
    id("com.android.library")
}
// Made by tools/make_test_catalogs.py before the tests run. New keys every time, never committed.
val testCatalogs = "build/test-catalogs"
android {
    namespace = "com.goreecloud.appstore.trust"
    compileSdk { version = release(37) { minorApiLevel = 1 } }
    defaultConfig {
        // Android 12. sigstore-tuf needs BigInteger.intValueExact, and quiet updates need Android 12 too.
        minSdk = 31
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    compileOptions {
        // sigstore-tuf uses functions that Android 12 does not have. The app needs this too.
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    sourceSets {
        // The same tests run on the build computer and on Android.
        for (name in listOf("test", "androidTest")) getByName(name) {
            java.directories += "src/sharedTest/java"
            kotlin.directories += "src/sharedTest/java"
            resources.directories += testCatalogs
        }
    }
    packaging {
        resources.excludes += setOf("META-INF/versions/**", "META-INF/DEPENDENCIES", "META-INF/LICENSE*", "META-INF/NOTICE*", "META-INF/INDEX.LIST")
    }
}
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
dependencies {
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.1.5")
    // A release candidate. The store can't be called Stable on it. See ../README.md.
    implementation("dev.sigstore:sigstore-tuf:3.0.0-rc1") {
        // Its web clients. The app brings its own source, so they would only add size and risk.
        exclude(group = "dev.sigstore", module = "sigstore-http")
        exclude(group = "com.google.http-client")
    }
    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
}
