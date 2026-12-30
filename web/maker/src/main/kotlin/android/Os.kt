package android.os

import java.io.File

class ParcelFileDescriptor private constructor(val path: String) {
  companion object {
    const val MODE_READ_ONLY = 0
    fun open(file: File, mode: Int) = ParcelFileDescriptor(file.path)
  }
}
