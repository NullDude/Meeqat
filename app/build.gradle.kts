plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.meeqat.prayer"
    compileSdk = 34

    defaultConfig {
        buildConfigField("double", "SADIQ_ANGLE", "0.0")
        // The app's own package id: ميقات installs beside the build it was made from, with its own data, and no
        // update of one can ever land on the other.
        applicationId = "com.meeqat.prayer"
        minSdk = 26
        targetSdk = 34
        // Above the 30 that was the last upload to his Drive, so this build installs over it in place, and above
        // v31's trial package at 23 so it still installs over his own app.
        versionCode = 11
        versionName = "1.6.19"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    // No signing material lives in this tree and none is ever in a ZIP. The shareable build reads its key from the
    // environment; the compare variant reads a fixed debug key, if one is present, so every build installs over the
    // one before it.

    // The preview builds get a key of their own, and that key is never in this tree and never in a ZIP: it is read
    // from the environment, so no shared archive can carry it. The release key stays for the release build only.
    // The shareable build carries a key of its own, made for this app and kept out of this tree and out of every
    // ZIP, exactly like the preview key: it is read from the environment.
    val meeqatStore = System.getenv("MEEQAT_STORE")
    val meeqatPass = System.getenv("MEEQAT_PASS")
    val meeqatAlias = System.getenv("MEEQAT_ALIAS")
    val hasMeeqatKey = meeqatStore != null && meeqatPass != null && meeqatAlias != null
    val previewStore = System.getenv("MEEQAT_PREVIEW_STORE")
    val previewPass = System.getenv("MEEQAT_PREVIEW_PASS")
    val previewAlias = System.getenv("MEEQAT_PREVIEW_ALIAS")
    val hasPreviewKey = previewStore != null && previewPass != null && previewAlias != null
    // One fixed key for every compare build, committed with the repo. A CI runner makes a fresh debug key on each
    // run, so builds from two runs carry different certificates and Android refuses to install one over the other.
    // This is a debug key only: no release key is in this repository.
    val compareKeystore = file("compare-debug.jks")
    val hasCompareKey = compareKeystore.exists()
    signingConfigs {
        if (hasCompareKey) {
            create("comparedebug") {
                storeFile = compareKeystore
                storePassword = "android"
                keyAlias = "androiddebugkey"
                keyPassword = "android"
            }
        }
        if (hasMeeqatKey) {
            create("meeqat") {
                storeFile = file(meeqatStore!!)
                storePassword = meeqatPass
                keyAlias = meeqatAlias
                keyPassword = meeqatPass
            }
        }
        if (hasPreviewKey) {
            create("previewkey") {
                storeFile = file(previewStore!!)
                storePassword = previewPass
                keyAlias = previewAlias
                keyPassword = previewPass
            }
        }
    }

    buildTypes {
        // TEST-ONLY build for Preview: own package id, arm64 only, R8 on to stay under 25 MB.
        // Signed with a key made for preview builds alone, read from the environment: the machine's debug key cannot
        // update a build made on another machine, and the release key must never sign a test build.
        create("preview") {
            initWith(getByName("release"))
            isMinifyEnabled = true
            isShrinkResources = false
            if (hasPreviewKey) signingConfig = signingConfigs.getByName("previewkey")
            applicationIdSuffix = ".preview"
            versionNameSuffix = "-preview-test"
            matchingFallbacks += "release"
            // No ABI restriction: the test phone is 32-bit, so every build must ship armeabi-v7a as well.
        }
        // The same test build under its own package id, so it installs beside an older preview instead of replacing
        // it: the update chain of the old build stays untouched and nothing on his phone is lost.
        create("preview2") {
            initWith(getByName("preview"))
            applicationIdSuffix = ".preview2"
            // Two icons on his home screen must not carry the same name.
            resValue("string", "app_name", "ميقات (تجريبي ٢)")
            matchingFallbacks += "release"
        }
        // Experimental: same app, but الفجر الصادق comes from 16.3 degrees below the horizon and the table is not read.
        create("preview3") {
            initWith(getByName("preview"))
            applicationIdSuffix = ".preview3"
            resValue("string", "app_name", "ميقات (تجريبي ٣)")
            buildConfigField("double", "SADIQ_ANGLE", "-16.3")
            matchingFallbacks += "release"
        }
        // The build that is installed for testing: v31's identity (com.meeqat.prayer.trial), no shrinking, signed
        // only with the preview key from the environment. Nothing here can produce the real app's package.
        create("trial") {
            initWith(getByName("release"))
            // R8 on, exactly as v31 shipped: it is what keeps the APK at v31's weight (about 23 MB) so a single
            // installable file fits the upload limit. mapping.txt is kept and uploaded with the build.
            isMinifyEnabled = true
            isShrinkResources = false
            applicationIdSuffix = ".trial"
            matchingFallbacks += "release"
            if (hasPreviewKey) signingConfig = signingConfigs.getByName("previewkey")
        }
        // TEST-ONLY, built by CI for the side-by-side comparison: the same app under its own package id so it
        // installs beside the original app without touching it. Signed with the fixed compare debug key above, so every build
        // installs over the one before it; that key is a debug key, and no release key is in this repository.
        create("compare") {
            initWith(getByName("trial"))
            applicationIdSuffix = ".compare"
            resValue("string", "app_name", "ميقات")
            matchingFallbacks += "release"
            if (!hasPreviewKey) {
                // Hard stop, no fallback. A runner's own debug key differs from every other runner's, so two builds
                // signed that way carry different certificates and Android refuses the second one with "App not
                // installed as package conflicts with an existing package" - exactly what he hit between vc29 and
                // vc30. If the fixed compare key is not in the tree, no compare build may be produced at all.
                if (!hasCompareKey) {
                    throw GradleException(
                        "app/compare-debug.jks is missing. The compare build is signed with that fixed debug key so " +
                        "each build installs over the one before it; refusing to fall back to the machine's debug key."
                    )
                }
                signingConfig = signingConfigs.getByName("comparedebug")
            }
        }
        // The build that goes out: ميقات under its own package id and its own key, so it installs beside the build
        // it was made from and never touches it or its data. R8 on, as every build since v31, and no log screen.
        release {
            isMinifyEnabled = true
            isShrinkResources = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (hasMeeqatKey) signingConfig = signingConfigs.getByName("meeqat")
        }
    }

    compileOptions {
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
    composeOptions {
        kotlinCompilerExtensionVersion = "1.5.14"
    }
    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
        // Native libraries travel compressed inside the APK and are unpacked at install time. Stored-and-aligned
        // libraries cost about 5 MB of download for the same code; this is the ordinary shipped configuration.
        jniLibs.useLegacyPackaging = true
    }
    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            isReturnDefaultValues = true
            // The machine has 2 GB of RAM and one core. Without a cap the Robolectric JVM grows until the kernel
            // kills the Gradle daemon mid-run, which looks like a build failure and hides the real test results.
            all { it.maxHeapSize = "640m"; it.forkEvery = 1 }
        }
    }
    lint {
        abortOnError = false
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.06.00")
    implementation(composeBom)
    androidTestImplementation(composeBom)

    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.3")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.navigation:navigation-compose:2.7.7")
    implementation("androidx.datastore:datastore-preferences:1.1.1")
    implementation("androidx.work:work-runtime-ktx:2.9.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    implementation("com.google.android.gms:play-services-location:21.3.0")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.8.1")
    testImplementation("org.robolectric:robolectric:4.12.2")
    testImplementation("androidx.test:core-ktx:1.5.0")
    testImplementation("androidx.test.ext:junit:1.1.5")
    testImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")

    androidTestImplementation("androidx.test.ext:junit:1.1.5")
    androidTestImplementation("androidx.test.espresso:espresso-core:3.5.1")
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
}
