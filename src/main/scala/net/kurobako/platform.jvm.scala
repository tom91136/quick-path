//> using target.platform jvm

package net.kurobako

import java.io.IOException
import java.io.InputStream
import java.net.URI
import java.nio.channels.FileChannel
import java.nio.charset.Charset
import java.nio.file.*
import java.security.MessageDigest
import scala.util.Using

private[kurobako] object platform {
  def fileStore(path: Path): FileStore = Files.getFileStore(path)

  def openZipFs(
      path: Path,
      encoding: Charset,
      create: Boolean,
      posixAttrs: Boolean,
      compression: Boolean
  ): FileSystem = FileSystems.newFileSystem(
    URI.create(s"jar:${path.toUri}"),
    java.util.Map.of(
      "create",
      create.toString,
      "encoding",
      encoding.name,
      "enablePosixFileAttributes",
      posixAttrs.toString,
      "compressionMethod",
      if (compression) "DEFLATED" else "STORED"
    )
  )

  def digestBytes(in: InputStream, algorithm: String, bufferSize: Int): Array[Byte] = {
    val digest = MessageDigest.getInstance(algorithm)
    val buffer = Array.ofDim[Byte](bufferSize)
    var read   = in.read(buffer)
    while (read != -1) {
      digest.update(buffer, 0, read)
      read = in.read(buffer)
    }
    digest.digest()
  }

  def move(source: Path, target: Path, replaceExisting: Boolean): Path =
    if (replaceExisting) Files.move(source, target, StandardCopyOption.REPLACE_EXISTING)
    else Files.move(source, target)

  def atomicMove(source: Path, target: Path): Path =
    Files.move(source, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)

  def syncDir(dir: Path): Unit =
    try Using.resource(FileChannel.open(dir, StandardOpenOption.READ))(_.force(true))
    catch {
      case _: (IOException | UnsupportedOperationException) => ()
    }
}
