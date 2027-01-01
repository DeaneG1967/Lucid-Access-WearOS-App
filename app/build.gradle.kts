import org.gradle.testing.jacoco.tasks.JacocoReport

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
    jacoco
}

base {
    archivesName.set("LucidAccess")
}

android {
    namespace = "com.droid.lucidgravitywatch"
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }

    defaultConfig {
        applicationId = "com.droid.wearoslucidwatch"
        minSdk = 26
        targetSdk = 36
        versionCode = 39
        versionName = "2.1.6"
    }

    // Release signing is optional: it needs the private keystore (never committed) and its
    // passwords in the environment. Without them, debug builds use the standard debug key and
    // release builds are left unsigned, so anyone can build and test the project.
    val releaseKeystore = file("keystore/release.jks")
    val releaseStorePassword = providers.environmentVariable("KEYSTORE_PASSWORD").orNull
    val releaseKeyPassword = providers.environmentVariable("KEY_PASSWORD").orNull
    val hasReleaseSigning = releaseKeystore.exists() &&
        !releaseStorePassword.isNullOrEmpty() &&
        !releaseKeyPassword.isNullOrEmpty()

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = releaseKeystore
                storePassword = releaseStorePassword
                keyAlias = providers.environmentVariable("KEY_ALIAS").orNull ?: "releaseKey"
                keyPassword = releaseKeyPassword
                enableV1Signing = true
                enableV2Signing = true
                enableV3Signing = true
            }
        }
    }

    buildTypes {
        debug {
            enableUnitTestCoverage = true
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = signingConfigs.findByName("release")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        aidl = false
        buildConfig = true
        shaders = false
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            isReturnDefaultValues = true
            all {
                it.extensions.configure(org.gradle.testing.jacoco.plugins.JacocoTaskExtension::class.java) {
                    isIncludeNoLocationClasses = true
                    excludes = listOf("jdk.internal.*")
                }
                // Lets Robolectric (GraphicsMode.NATIVE) render real pixels for captureToImage()
                it.systemProperty("robolectric.pixelCopyRenderMode", "hardware")
                // With LUCID_SCREENSHOT_DIR set, a test also writes the README pictures there.
                // Gradle has to know: otherwise a run whose results come from the build cache
                // (a change to the docs or to a workflow only) draws nothing, and the check for
                // the pictures in CI fails although nothing is wrong.
                val screenshotDir = providers.environmentVariable("LUCID_SCREENSHOT_DIR").orNull.orEmpty()
                it.inputs.property("lucidScreenshotDir", screenshotDir)
                if (screenshotDir.isNotEmpty()) it.outputs.dir(screenshotDir)
            }
        }
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

tasks.register<JacocoReport>("jacocoTestReport") {
    dependsOn("testDebugUnitTest")
    reports {
        xml.required.set(true)
        html.required.set(true)
    }
    val fileFilter = listOf(
        "**/R.class",
        "**/R$*.class",
        "**/BuildConfig.*",
        "**/Manifest*.*",
        "**/*Test*.*",
        "android/**/*.*",
        "**/theme/**",
        "**/MainActivity*"
    )
    val javaClasses = fileTree(layout.buildDirectory.dir("intermediates/javac/debug/compileDebugJavaWithJavac/classes")) {
        exclude(fileFilter)
    }
    val kotlinClasses = fileTree(layout.buildDirectory.dir("tmp/kotlin-classes/debug")) {
        exclude(fileFilter)
    }
    val runtimeJarClasses = fileTree(layout.buildDirectory.dir("intermediates/compile_app_classes_jar/debug")) {
        exclude(fileFilter)
    }
    classDirectories.setFrom(files(javaClasses, kotlinClasses, runtimeJarClasses))
    sourceDirectories.setFrom(files("$projectDir/src/main/java", "$projectDir/src/main/kotlin"))
    executionData.setFrom(
        fileTree(layout.buildDirectory) {
            include(
                "outputs/unit_test_code_coverage/debugUnitTest/testDebugUnitTest.exec",
                "jacoco/testDebugUnitTest.exec"
            )
        }
    )
}

kotlin {
    jvmToolchain(21)
}

dependencies {
    val composeBom = platform(libs.androidx.compose.bom)
    implementation(composeBom)
    testImplementation(composeBom)
    androidTestImplementation(composeBom)

    // Core Android & Lifecycle
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.activity.compose)

    // Compose & Wear OS Compose
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.wear.compose.foundation)
    implementation(libs.androidx.wear.compose.material3)
    implementation(libs.androidx.wear.input)

    // Tile and watch face complication
    implementation(libs.androidx.wear.tiles)
    implementation(libs.androidx.wear.protolayout)
    implementation(libs.androidx.wear.complications.data.source)
    implementation(libs.androidx.concurrent.futures)

    // "Open on phone", for handing the diagnostic log to the phone's mail app
    implementation(libs.androidx.wear.remote.interactions)

    // HTTP/2 gRPC Transport for Lucid Cloud API
    implementation(libs.okhttp)

    // Tooling
    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)

    // Local JVM Unit & Robolectric Integration/UI Tests
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.androidx.test.ext.junit)
    testImplementation(libs.androidx.compose.ui.test.junit4)

    // Instrumented tests
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.espresso.core)
}
