plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

android {
    namespace = "com.canbagi.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.canbagi.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0-spike"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        // ADR-007: Geçici test Company ID ve test servis UUID yapılandırması (kod içine gömülmez)
        buildConfigField("int", "TEST_COMPANY_ID", "0xFFFF")
        buildConfigField("String", "TEST_SERVICE_UUID", "\"0000cb01-0000-1000-8000-00805f9b34fb\"")
        // Çoklu atlama (hop > 1) varsayılan KAPALI; release derlemesinde her zaman kilitli false
        buildConfigField("boolean", "MULTI_HOP_ENABLED", "false")
        val gitSha = runCatching {
            providers.exec {
                commandLine("git", "rev-parse", "--short", "HEAD")
            }.standardOutput.asText.get().trim().ifBlank { "unknown" }
        }.getOrDefault("unknown")
        buildConfigField("String", "GIT_SHA", "\"$gitSha\"")
    }

    flavorDimensions += "scanPolicy"
    productFlavors {
        create("standard") {
            dimension = "scanPolicy"
            // ADR-006: Varsayılan derlemede BLUETOOTH_SCAN için neverForLocation KULLANILMAZ
            buildConfigField("boolean", "NEVER_FOR_LOCATION_VARIANT", "false")
        }
        create("nflTest") {
            dimension = "scanPolicy"
            // Faz 0 karşılaştırma testi için yan yana kurulabilen varyant
            applicationIdSuffix = ".nfltest"
            versionNameSuffix = "-nfl"
            buildConfigField("boolean", "NEVER_FOR_LOCATION_VARIANT", "true")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            buildConfigField("boolean", "MULTI_HOP_ENABLED", "false")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        create("demoMultiHop") {
            initWith(getByName("debug"))
            matchingFallbacks += listOf("debug")
            applicationIdSuffix = ".demomultihop"
            versionNameSuffix = "-demomultihop"
            buildConfigField("boolean", "MULTI_HOP_ENABLED", "true")
        }
    }

    sourceSets {
        getByName("demoMultiHop") {
            java.srcDirs("src/debug/java")
            res.srcDirs("src/debug/res")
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

    lint {
        abortOnError = true
        warningsAsErrors = false
        error += "UnusedResources"
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.all {
            // Conscrypt native library lookup ("Windows".toLowerCase()) fails under Turkish locale ("wındows")
            it.jvmArgs("-Duser.language=en", "-Duser.country=US")
        }
    }
}

dependencies {
    implementation(project(":protocol"))
    implementation(project(":core"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    implementation(libs.sqlcipher.android)
    implementation(libs.androidx.work.runtime.ktx)

    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.ui.test.junit4)
    debugImplementation(libs.androidx.ui.tooling)
    debugImplementation(libs.androidx.ui.test.manifest)
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

// Düzeltme Turu 1 (2h) + Faz 3 (A1): Test kriptosu (AesGcmLocationSealer, JvmEcdsaP256Signer, sabit test deviceKey)
// üretim/main/release kaynaklarında ASLA referans edilemez.
val verifyNoTestCryptoInRelease by tasks.registering {
    group = "verification"
    description = "Fails build if test-only crypto (AesGcmLocationSealer, JvmEcdsaP256Signer, hardcoded test deviceKey) is present in main/release sources."
    doLast {
        val appForbidden = listOf(
            "AesGcmLocationSealer",
            "JvmEcdsaP256Signer",
            "ByteArray(32) { (0x40 + it).toByte() }"
        )
        val protocolForbidden = listOf("AesGcmLocationSealer")
        val appRoots = listOf(
            file("src/main"),
            file("src/release")
        )
        val protocolRoots = listOf(
            rootProject.file("protocol/src/main")
        )
        val violations = mutableListOf<String>()
        for (root in appRoots) {
            if (!root.exists()) continue
            root.walkTopDown().filter { it.isFile && (it.extension == "kt" || it.extension == "java") }.forEach { f ->
                val text = f.readText(Charsets.UTF_8)
                for (token in appForbidden) {
                    if (text.contains(token)) {
                        violations.add("${f.relativeTo(rootProject.projectDir)} contains forbidden test-only symbol '$token'")
                    }
                }
            }
        }
        for (root in protocolRoots) {
            if (!root.exists()) continue
            root.walkTopDown().filter { it.isFile && (it.extension == "kt" || it.extension == "java") }.forEach { f ->
                val text = f.readText(Charsets.UTF_8)
                for (token in protocolForbidden) {
                    if (text.contains(token)) {
                        violations.add("${f.relativeTo(rootProject.projectDir)} contains forbidden test-only symbol '$token'")
                    }
                }
            }
        }
        if (violations.isNotEmpty()) {
            throw GradleException("Release crypto guard failed:\n" + violations.joinToString("\n"))
        }
    }
}

tasks.named("check") {
    dependsOn(verifyNoTestCryptoInRelease)
    dependsOn("verifyNoCleartextInRelease")
}
tasks.matching { it.name.contains("Release", ignoreCase = true) && it.name.startsWith("compile") }.configureEach {
    dependsOn(verifyNoTestCryptoInRelease)
    dependsOn("verifyNoCleartextInRelease")
}

// Faz 8 A2: Release manifesti ve main/release network_security_config içinde cleartext izni ASLA bulunamaz.
val verifyNoCleartextInRelease by tasks.registering {
    group = "verification"
    description = "Fails build if main or release manifests/network_security_config permit cleartext HTTP traffic."
    doLast {
        val checkedFiles = listOf(
            file("src/main/AndroidManifest.xml"),
            file("src/release/AndroidManifest.xml"),
            file("src/main/res/xml/network_security_config.xml"),
            file("src/release/res/xml/network_security_config.xml")
        )
        val forbidden = listOf(
            "cleartextTrafficPermitted=\"true\"",
            "usesCleartextTraffic=\"true\""
        )
        val violations = mutableListOf<String>()
        for (f in checkedFiles) {
            if (!f.exists()) continue
            val text = f.readText(Charsets.UTF_8)
            for (tok in forbidden) {
                if (text.contains(tok, ignoreCase = true)) {
                    violations.add("${f.relativeTo(projectDir)} permits cleartext via '$tok'")
                }
            }
        }
        val mainManifest = file("src/main/AndroidManifest.xml").readText(Charsets.UTF_8)
        if (!mainManifest.contains("usesCleartextTraffic=\"false\"")) {
            violations.add("src/main/AndroidManifest.xml must explicitly set android:usesCleartextTraffic=\"false\"")
        }
        if (violations.isNotEmpty()) {
            throw GradleException("Release cleartext guard failed:\n" + violations.joinToString("\n"))
        }
    }
}
