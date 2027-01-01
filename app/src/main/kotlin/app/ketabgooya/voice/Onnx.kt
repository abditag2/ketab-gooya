package app.ketabgooya.voice

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.LongBuffer

internal object Onnx {
  val env: OrtEnvironment = OrtEnvironment.getEnvironment()

  /** [keep]: what a run needed stays with the session for the next one, which is faster; a network that now and then gets something long gives it back. */
  fun session(file: File, threads: Int, keep: Boolean = true): OrtSession = OrtSession.SessionOptions().use { o ->
    o.setIntraOpNumThreads(threads)
    o.setCPUArenaAllocator(keep)
    env.createSession(file.path, o)
  }

  fun floats(data: FloatArray, vararg shape: Long): OnnxTensor {
    // ONNX Runtime needs a direct buffer even for an empty tensor (a cache before the first step)
    val b = ByteBuffer.allocateDirect(maxOf(4, data.size * 4)).order(ByteOrder.nativeOrder()).asFloatBuffer()
    b.put(data).flip()
    return OnnxTensor.createTensor(env, b, shape)
  }

  fun longs(data: LongArray, vararg shape: Long): OnnxTensor = OnnxTensor.createTensor(env, LongBuffer.wrap(data), shape)

  fun OrtSession.Result.tensor(name: String): OnnxTensor = get(name).get() as OnnxTensor

  fun OnnxTensor.toFloats(): FloatArray = floatBuffer.let { b: FloatBuffer -> FloatArray(b.remaining()).also { b.get(it) } }

  fun readFloats(file: File): FloatArray {
    val b = ByteBuffer.wrap(file.readBytes()).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
    return FloatArray(b.remaining()).also { b.get(it) }
  }
}
