import java.util.Properties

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
    // The number comes from scripts/release.sh; a build of your own is "dev". 0.2.1 has the code 201.
    val version = providers.gradleProperty("appVersion").orNull
    versionName = version ?: "dev"
    // Where the words go that people send to help (docs/IMPROVE.md). Empty: nobody is asked and nothing is sent.
    buildConfigField("String", "IMPROVE_URL", "\"${providers.gradleProperty("improveUrl").getOrElse("")}\"")
    versionCode = version?.split(".")?.fold(0) { code, part -> code * 100 + part.toInt() } ?: 1
  }
  // Releases are signed when KETAB_KEY names a file with `storeFile` and `password` (see CONTRIBUTING.md); never put it here.
  val key = System.getenv("KETAB_KEY")?.let { path -> Properties().apply { file(path).inputStream().use(::load) } }
  if (key != null) signingConfigs.create("release") {
    storeFile = file(key.getProperty("storeFile"))
    storePassword = key.getProperty("password")
    keyAlias = "ketab-gooya"
    keyPassword = key.getProperty("password")
  }
  buildTypes { release { signingConfig = signingConfigs.findByName("release") } }
  splits {
    abi { isEnable = true; reset(); include("arm64-v8a", "x86_64"); isUniversalApk = false }
  }
  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
  }
  buildFeatures { compose = true; buildConfig = true }
  androidResources {
    noCompress += listOf("onnx", "data")
    ignoreAssetsPatterns += listOf("!g2p_encoder.onnx", "!g2p_decoder.onnx", "!words.tsv")  // only the iPhone app still reads with these
    if (file("src/main/assets/models/big_voice.onnx").exists()) ignoreAssetsPatterns += listOf("!pocket_flow.onnx", "!pocket_decoder.onnx", "!pocket_text.bin")  // the older voice is not needed then
  }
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
