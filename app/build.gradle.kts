plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}
android {
    namespace = "com.snowtouch.probe"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.snowtouch.probe"
        minSdk = 28
        targetSdk = 35
        versionCode = 1
        versionName = "0.1-m0"
    }
    buildTypes {
        release {
            // For private installation: the same local key as the debug build, but not debuggable, so it runs faster.
            signingConfig = signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}
dependencies {
    implementation(project(":physics"))
    implementation("androidx.annotation:annotation:1.9.1")
    testImplementation("junit:junit:4.13.2")
}
