plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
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
            isMinifyEnabled = false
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
    }
}

dependencies {
    implementation(project(":protocol"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)

    testImplementation(libs.junit)
    debugImplementation(libs.androidx.ui.tooling)
}
