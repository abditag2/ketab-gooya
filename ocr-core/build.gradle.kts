plugins { alias(libs.plugins.android.library) }

// Kotlin port of ketab-ocr from github.com/saeid-h/ketab-ocr-apps; see licenses/.
android {
  namespace = "io.github.saeidh.ketab.core"
  compileSdk = libs.versions.compileSdk.get().toInt()
  buildToolsVersion = libs.versions.buildTools.get()
  defaultConfig { minSdk = libs.versions.minSdk.get().toInt() }
  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
  }
}

dependencies {
  api(libs.onnxruntime.android)
  api(libs.opencv)
}
