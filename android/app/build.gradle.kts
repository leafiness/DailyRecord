plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.kapt")
}

android {
    namespace = "com.dailyrecord.app"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.dailyrecord.app"
        minSdk = 23
        targetSdk = 36
        versionCode = 181
        versionName = "2.21.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables { useSupportLibrary = true }
    }

    signingConfigs {
        create("release") {
            storeFile = file("dailyrecord-release.jks")
            storePassword = "dailyrecord2026"
            keyAlias = "dailyrecord"
            keyPassword = "dailyrecord2026"
        }
    }

    buildTypes {
        getByName("release") {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures { compose = true }

    packaging {
        resources { excludes += "/META-INF/{AL2.0,LGPL2.1}" }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    // v2.15.0 Compose BOM 2026.09.00（Compose ui 1.12.1，对齐 haze 官方 sample）
    // 不用 2026.12.00：其 ui 1.13.1 要求 compileSdk 37 + AGP 9.1+
    val composeBom = platform("androidx.compose:compose-bom:2026.09.00")
    implementation(composeBom)

    implementation("androidx.core:core-ktx:1.16.0")
    implementation("androidx.fragment:fragment-ktx:1.8.9")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.9.2")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.2")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")

    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    debugImplementation("androidx.compose.ui:ui-tooling")

    implementation("androidx.navigation:navigation-compose:2.9.0")

    implementation("androidx.room:room-runtime:2.8.5")
    implementation("androidx.room:room-ktx:2.8.5")
    // Room 注解处理改用 KAPT（KSP 2.4.x 尚未发布到仓库）
    kapt("androidx.room:room-compiler:2.8.5")
    // Room 2.8.5 的 XMP 只支持 metadata 2.2.0，Kotlin 2.4.21 生成 2.4.0；强制新版解析库
    kapt("org.jetbrains.kotlin:kotlin-metadata-jvm:2.4.21")

    implementation("androidx.datastore:datastore-preferences:1.1.6")
    implementation("androidx.biometric:biometric:1.1.0")

    // 桌面小组件（Glance，Compose 技术栈）
    implementation("androidx.glance:glance-appwidget:1.1.1")
    implementation("androidx.glance:glance-material3:1.1.1")

    // 晶透磨砂已按 CarOne/COUI 参考实现改为纯色卡片 + 胶囊底栏，不再依赖 haze 实时模糊
}
