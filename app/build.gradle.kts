plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    jacoco
}

android {
    namespace = "com.atom.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.atom.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "0.1"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        // The Pixel 7 (and every other phone this targets) is arm64-v8a only. onnxruntime-android
        // bundles native libraries for every ABI; without this the debug APK is ~160MB instead of ~25MB.
        ndk {
            abiFilters += "arm64-v8a"
        }
    }

    buildTypes {
        debug {
            enableUnitTestCoverage = true
        }
        release {
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            // android.util.Log calls (OpenAiTextToSpeech's failure logging) would otherwise throw
            // "not mocked" in a plain JVM unit test - this makes every mocked Android framework
            // method return a default value instead, same as the real class being a no-op.
            isReturnDefaultValues = true
        }
    }

    lint {
        abortOnError = true
        warningsAsErrors = true
        // Deliberately not actionable: these just nag that a pinned version (AGP/Kotlin/compileSdk/
        // a library) isn't the newest one, which CLAUDE.md's pinning policy already covers.
        disable += setOf("GradleDependency", "NewerVersionAvailable", "OldTargetApi", "ObsoleteLintCustomCheck")
        // This targets one physical Pixel 7, never ChromeOS/an x86_64 emulator, so there's
        // nothing to fix - the arm64-v8a-only abiFilters above is deliberate (see its own comment).
        disable += "ChromeOsAbiSupport"
    }
}

jacoco {
    toolVersion = "0.8.12"
}

tasks.register<JacocoReport>("jacocoDebugReport") {
    dependsOn("testDebugUnitTest")
    group = "verification"
    description = "Generates a JaCoCo XML coverage report from the debug unit tests."

    reports {
        xml.required.set(true)
        html.required.set(false)
    }

    val fileFilter = listOf(
        "**/R.class", "**/R$*.class", "**/BuildConfig.*", "**/Manifest*.*",
        "**/*Test*.*", "android/**/*.*",
    )
    // AGP's built-in Kotlin compiler output; there's no separate javac output since this
    // project has no Java sources (compileDebugJavaWithJavac is NO-SOURCE).
    val kotlinClasses = layout.buildDirectory.dir("intermediates/built_in_kotlinc/debug/compileDebugKotlin/classes")

    classDirectories.setFrom(files(kotlinClasses).asFileTree.matching { exclude(fileFilter) })
    sourceDirectories.setFrom(files("src/main/java"))
    executionData.setFrom(layout.buildDirectory.file("outputs/unit_test_code_coverage/debugUnitTest/testDebugUnitTest.exec"))
}

tasks.withType<Test> {
    // The CI runner's whole Docker VM has ~7.7GB shared across GitLab CE, SonarQube and this
    // build container at once, and without an explicit cap a forked test JVM's heap follows
    // normal JVM ergonomics (a fraction of whatever memory it detects as available) rather than
    // anything actually free on this VM once GitLab and SonarQube's own footprints are
    // accounted for. That's a plausible contributor to the Gradle daemon OOM-crashing mid-build
    // seen on pipelines #202/#205/#209. Deliberately not touching maxParallelForks: Gradle's own
    // default there is already 1, and raising it would only add a second concurrent JVM - working
    // against the point of this change on a memory-constrained box.
    maxHeapSize = "512m"
}

configurations {
    // Unit tests run on the host JVM, not a device, so they need the desktop onnxruntime
    // build instead of onnxruntime-android - without this exclude, both end up on the test
    // classpath (onnxruntime-android via `implementation`, inherited by the test variant) and
    // collide, since they publish the same ai.onnxruntime.* classes with different native libs.
    testImplementation {
        exclude(group = "com.microsoft.onnxruntime", module = "onnxruntime-android")
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.onnxruntime.android)
    implementation(libs.okhttp)
    implementation(libs.kotlinx.serialization.json)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.onnxruntime.desktop)

    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.ui.test.junit4)

    debugImplementation(libs.androidx.ui.tooling)
    debugImplementation(libs.androidx.ui.test.manifest)
}
