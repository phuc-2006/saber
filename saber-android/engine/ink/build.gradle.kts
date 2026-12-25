plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.saber.android.engine.ink"
    compileSdk = 36

    defaultConfig {
        minSdk = 29
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    kotlinOptions {
        jvmTarget = "21"
    }

    buildFeatures {
        compose = true
    }
}

dependencies {
    implementation(project(":core:model"))
    implementation(project(":core:designsystem"))
    implementation(project(":core:pdf"))

    api(libs.androidx.ink.authoring)
    api(libs.androidx.ink.authoring.compose)
    api(libs.androidx.ink.brush)
    api(libs.androidx.ink.brush.compose)
    api(libs.androidx.ink.strokes)
    api(libs.androidx.ink.rendering)
    api(libs.androidx.ink.geometry)
    api(libs.androidx.ink.geometry.compose)
    api(libs.androidx.ink.storage)
    api(libs.androidx.graphics.core)
    api(libs.androidx.input.motionprediction)

    implementation(libs.androidx.core.ktx)
    implementation(libs.kotlinx.coroutines.android)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}
