import org.jetbrains.kotlin.gradle.dsl.JvmTarget

val kuiklyVersion = "2.32.0-2.1.21"

plugins {
  kotlin("multiplatform")
  id("com.android.library")
  id("com.google.devtools.ksp")
}

kotlin {
  androidTarget {
    compilations.all {
      compileTaskProvider.configure {
        compilerOptions {
          jvmTarget.set(JvmTarget.JVM_17)
        }
      }
    }
  }

  sourceSets {
    commonMain.dependencies {
      implementation("com.tencent.kuikly-open:core:$kuiklyVersion")
      implementation("com.tencent.kuikly-open:core-annotations:$kuiklyVersion")
    }
  }
}

android {
  namespace = "com.a3.teleprompter.shared"
  compileSdk = 36
  compileSdkMinor = 1
  buildToolsVersion = "36.0.0"

  defaultConfig {
    minSdk = 24
  }

  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
  }
}

dependencies {
  compileOnly("com.tencent.kuikly-open:core-ksp:$kuiklyVersion") {
    add("kspAndroid", this)
  }
}
