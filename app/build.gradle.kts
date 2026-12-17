plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    // Uncomment setelah menambahkan app/agconnect-services.json (HMS Push)
    // id("com.huawei.agconnect")
}

android {
    namespace = "com.example.parentalcontrol"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.example.parentalcontrol"
        minSdk = 26
        targetSdk = 34
        versionCode = 1
        versionName = "1.0"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        debug {
            isMinifyEnabled = false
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
        viewBinding = true
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.constraintlayout:constraintlayout:2.1.4")
    implementation("androidx.activity:activity-ktx:1.9.2")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.4")
    implementation("androidx.work:work-runtime-ktx:2.9.1")

    // Firebase (sinkron aturan & status perangkat / remote control)
    implementation(platform("com.google.firebase:firebase-bom:33.2.0"))
    implementation("com.google.firebase:firebase-database-ktx")
    implementation("com.google.firebase:firebase-auth-ktx")

    // Huawei Push Kit (perintah real-time). Perangkat dengan GMS tetap bisa pakai polling Firebase.
    implementation("com.huawei.hms:push:6.13.0.300")
}
