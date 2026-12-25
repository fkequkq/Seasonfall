import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}
// The release key lives outside the repository. Without it, release builds are signed with the local debug key.
val signing = file(System.getProperty("user.home") + "/seasonfall-signing/signing.properties")

android {
    namespace = "io.github.fkequkq.seasonfall"
    compileSdk = 35
    defaultConfig {
        applicationId = "io.github.fkequkq.seasonfall"
        minSdk = 28
        targetSdk = 35
        versionCode = 10
        versionName = "1.0.0"
    }
    signingConfigs {
        if (signing.exists()) create("release") {
            val p = Properties().apply { signing.inputStream().use { load(it) } }
            storeFile = signing.resolveSibling(p.getProperty("storeFile"))
            storePassword = p.getProperty("storePassword")
            keyAlias = p.getProperty("keyAlias")
            keyPassword = p.getProperty("keyPassword")
        }
    }
    buildTypes {
        release {
            signingConfig = signingConfigs.getByName(if (signing.exists()) "release" else "debug")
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
