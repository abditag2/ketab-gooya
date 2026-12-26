plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.kotlin.compose)
}

android {
  namespace = "app.ketabgooya"
  compileSdk = libs.versions.compileSdk.get().toInt()
  buildToolsVersion = libs.versions.buildTools.get()
  defaultConfig {
    applicationId = "app.ketabgooya"
    minSdk = 29
    targetSdk = libs.versions.targetSdk.get().toInt()
    versionCode = 1
    versionName = "0.1.0"
  }
  splits {
    abi { isEnable = true; reset(); include("arm64-v8a", "x86_64"); isUniversalApk = false }
  }
  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
  }
  buildFeatures { compose = true }
  androidResources { noCompress += listOf("onnx") }
  packaging { jniLibs.useLegacyPackaging = true }
}

dependencies {
  implementation(project(":ocr-core"))
  implementation(libs.androidx.activity.compose)
  implementation(platform(libs.androidx.compose.bom))
  implementation(libs.androidx.compose.material3)
  implementation(libs.androidx.compose.material.icons)
  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.core)
  implementation(libs.androidx.media3.exoplayer)
  implementation(libs.androidx.media3.session)
  implementation(libs.androidx.work.runtime)
  testImplementation(libs.junit)
  testImplementation(libs.org.json)
  testImplementation("com.microsoft.onnxruntime:onnxruntime:${libs.versions.onnxruntime.get()}")  // the desktop build: voices run on the JVM
}

tasks.withType<Test>().configureEach { testLogging { showStandardStreams = true } }
