import org.jetbrains.kotlin.gradle.dsl.JvmTarget

val kuiklyVersion = "2.32.0-2.1.21"

plugins {
  id("com.android.application")
  kotlin("android")
}

android {
  namespace = "com.a3.teleprompter"
  compileSdk = 36
  compileSdkMinor = 1
  buildToolsVersion = "36.0.0"

  defaultConfig {
    applicationId = "com.a3.teleprompter"
    minSdk = 24
    targetSdk = 36
    versionCode = 1
    versionName = "0.1.0"
  }

  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
  }
}

kotlin {
  compilerOptions {
    jvmTarget.set(JvmTarget.JVM_17)
  }
}

dependencies {
  implementation(project(":shared"))
  implementation("com.tencent.kuikly-open:core-render-android:$kuiklyVersion")
  implementation("com.tencent.kuikly-open:core:$kuiklyVersion")
  implementation("androidx.appcompat:appcompat:1.6.1")
}
