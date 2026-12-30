import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
  kotlin("jvm") version libs.versions.kotlin.get()
  application
}

// The app's own code for reading and speaking a book, compiled for a computer. What it needs of Android is in Android.kt and OpenCv.kt.
sourceSets.main {
  kotlin.srcDir("../../ocr-core/src/main/kotlin")
  kotlin.srcDir("../../app/src/main/kotlin")
  resources.srcDir("../../app/src/main/resources")  // the clean-up network
}
val appRoot = file("../../app/src/main/kotlin")
sourceSets.main.get().kotlin.exclude { f ->
  f.file.startsWith(appRoot) && !f.isDirectory && f.file.parentFile.name !in setOf("book", "voice")
}

dependencies {
  implementation("com.microsoft.onnxruntime:onnxruntime:${libs.versions.onnxruntime.get()}")
  implementation("org.openpnp:opencv:4.9.0-0")  // OpenCV for computers, with its native library
  implementation(libs.org.json)
}

java { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
kotlin { compilerOptions { jvmTarget = JvmTarget.JVM_17 } }
application { mainClass = "app.ketabgooya.web.MainKt" }
