package org.opencv.android

object OpenCVLoader {
  fun initLocal(): Boolean = runCatching { nu.pattern.OpenCV.loadLocally() }.isSuccess
}
