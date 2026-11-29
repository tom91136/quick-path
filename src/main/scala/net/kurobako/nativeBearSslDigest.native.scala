//> using target.platform native

package net.kurobako

import java.io.InputStream
import scala.scalanative.unsafe.*
import scala.scalanative.unsigned.*

private[kurobako] object nativeBearSslDigest {
  def apply(in: InputStream, algorithm: String, bufferSize: Int): Array[Byte] = {
    val (algorithmId, digestLength) = algorithm match {
      case value if value.equalsIgnoreCase("MD5") => (1, 16)
      case value
          if value.equalsIgnoreCase("SHA") || value.equalsIgnoreCase("SHA-1") || value.equalsIgnoreCase("SHA1") =>
        (2, 20)
      case value if value.equalsIgnoreCase("SHA-256") || value.equalsIgnoreCase("SHA256") => (3, 32)
      case value if value.equalsIgnoreCase("SHA-512") || value.equalsIgnoreCase("SHA512") => (4, 64)
      case other => throw IllegalArgumentException(s"Unsupported digest algorithm: $other")
    }

    val context = bearSslDigest.quick_path_digest_new(algorithmId)
    if (context == null) throw IllegalStateException("BearSSL could not allocate a digest context")

    try {
      val buffer = Array.ofDim[Byte](bufferSize)
      var read   = in.read(buffer)
      while (read != -1) {
        if (read > 0) bearSslDigest.quick_path_digest_update(context, buffer.at(0), read.toCSize)
        read = in.read(buffer)
      }

      val result = Array.ofDim[Byte](digestLength)
      bearSslDigest.quick_path_digest_finish(context, result.at(0))
      result
    } finally bearSslDigest.quick_path_digest_free(context)
  }
}

@extern
private object bearSslDigest {
  def quick_path_digest_new(algorithm: CInt): CVoidPtr                                = extern
  def quick_path_digest_update(context: CVoidPtr, data: Ptr[Byte], size: CSize): Unit = extern
  def quick_path_digest_finish(context: CVoidPtr, result: Ptr[Byte]): Unit            = extern
  def quick_path_digest_free(context: CVoidPtr): Unit                                 = extern
}
