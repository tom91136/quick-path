//> using target.platform native
// XXX sjavatime 1.6.0 requires Scala 3.8+ (clashes with Scala 3.3 LTS scala.caps)
//> using dep org.ekrich::sjavatime::1.5.0

package net.kurobako

import java.io.IOException
import java.io.InputStream
import java.nio.channels.FileChannel
import java.nio.charset.Charset
import java.nio.file.*
import java.nio.file.attribute.UserPrincipalLookupService
import java.nio.file.spi.FileSystemProvider
import java.util.Collections
import java.util.Set
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import scala.jdk.CollectionConverters.*
import scala.util.Using

private[kurobako] object platform {
  def fileStore(path: Path): FileStore = NativeFileStore(path)

  def openZipFs(
      path: Path,
      encoding: Charset,
      create: Boolean,
      posixAttrs: Boolean,
      compression: Boolean
  ): FileSystem = {
    val _ = posixAttrs
    NativeZipFileSystem(path, encoding, create, compression)
  }

  def digestBytes(in: InputStream, algorithm: String, bufferSize: Int): Array[Byte] =
    nativeBearSslDigest(in, algorithm, bufferSize)

  def move(source: Path, target: Path, replaceExisting: Boolean): Path = {
    val options = if (replaceExisting) Seq[CopyOption](StandardCopyOption.REPLACE_EXISTING) else Nil
    try Files.move(source, target, options*)
    catch {
      case error: IOException
          if scala.scalanative.posix.errno.errno == scala.scalanative.posix.errno.EXDEV ||
            (error.getClass == classOf[IOException] &&
              Option(error.getMessage).exists(_.toLowerCase.contains("cross-device"))) =>
        if (Files.isDirectory(source, LinkOption.NOFOLLOW_LINKS)) throw error
        val copyOptions =
          if (replaceExisting) Seq[CopyOption](StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.COPY_ATTRIBUTES)
          else Seq[CopyOption](StandardCopyOption.COPY_ATTRIBUTES)
        Files.copy(source, target, copyOptions*): Unit
        Files.delete(source)
        target
    }
  }

  def atomicMove(source: Path, target: Path): Path =
    Files.move(source, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)

  def syncDir(dir: Path): Unit =
    try Using.resource(FileChannel.open(dir, StandardOpenOption.READ))(_.force(true))
    catch {
      case _: (IOException | UnsupportedOperationException) => ()
    }
}

private final class NativeZipFileSystem private (
    archive: Path,
    encoding: Charset,
    compression: Boolean,
    root: Path
) extends FileSystem {
  private var open = true

  override def close(): Unit = synchronized {
    if (open) {
      try writeArchive()
      finally {
        open = false
        deleteTree(root)
      }
    }
  }

  override def isOpen(): Boolean      = open
  override def isReadOnly(): Boolean  = false
  override def getSeparator(): String = "/"

  override def provider(): FileSystemProvider = FileSystems.getDefault.provider()

  override def getRootDirectories(): java.lang.Iterable[Path] =
    Collections.singletonList(root)

  override def getFileStores(): java.lang.Iterable[FileStore] =
    Collections.emptyList[FileStore]()

  override def supportedFileAttributeViews(): Set[String] =
    FileSystems.getDefault.supportedFileAttributeViews()

  override def getPath(first: String, more: Array[? <: String]): Path = {
    ensureOpen()
    val joined   = Paths.get(first, more.map(identity[String])*)
    val relative =
      if (joined.getNameCount == 0) Paths.get("")
      else if (joined.isAbsolute) joined.subpath(0, joined.getNameCount)
      else joined
    val resolved = root.resolve(relative).normalize()
    if (!resolved.startsWith(root)) throw InvalidPathException(joined.toString, "Path escapes the archive root")
    resolved
  }

  override def getPathMatcher(syntaxAndPattern: String): PathMatcher =
    FileSystems.getDefault.getPathMatcher(syntaxAndPattern)

  override def getUserPrincipalLookupService(): UserPrincipalLookupService =
    FileSystems.getDefault.getUserPrincipalLookupService()

  override def newWatchService(): WatchService = FileSystems.getDefault.newWatchService()

  private def ensureOpen(): Unit =
    if (!open) throw IllegalStateException("ZIP filesystem is closed")

  private def writeArchive(): Unit = {
    Option(archive.toAbsolutePath.getParent).foreach(Files.createDirectories(_))
    Using(new ZipOutputStream(
      Files.newOutputStream(archive, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING),
      encoding
    )) { out =>
      Using(Files.walk(root)) { paths =>
        paths.iterator().asScala
          .filter(_ != root)
          .toVector
          .sortBy(path => root.relativize(path).toString)
          .foreach(path => writeEntry(out, path))
      }.get
    }.get
  }

  private def writeEntry(out: ZipOutputStream, path: Path): Unit = {
    val relative  = root.relativize(path).iterator().asScala.map(_.toString).mkString("/")
    val directory = Files.isDirectory(path)
    val entry     = ZipEntry(if (directory) s"$relative/" else relative)
    entry.setTime(Files.getLastModifiedTime(path).toMillis)
    if (!compression && !directory) {
      val bytes = Files.readAllBytes(path)
      val crc   = CRC32()
      crc.update(bytes)
      entry.setMethod(ZipEntry.STORED)
      entry.setSize(bytes.length.toLong)
      entry.setCompressedSize(bytes.length.toLong)
      entry.setCrc(crc.getValue)
      out.putNextEntry(entry)
      out.write(bytes)
    } else {
      out.putNextEntry(entry)
      if (!directory) Files.copy(path, out): Unit
    }
    out.closeEntry()
  }

  private def deleteTree(path: Path): Unit =
    if (Files.exists(path))
      Using(Files.walk(path)) { paths =>
        paths.sorted(java.util.Comparator.reverseOrder()).forEachOrdered(Files.deleteIfExists(_))
      }.get
}

private object NativeZipFileSystem {
  def apply(archive: Path, encoding: Charset, create: Boolean, compression: Boolean): NativeZipFileSystem = {
    val absolute = archive.toAbsolutePath.normalize()
    if (!Files.exists(absolute) && !create) throw NoSuchFileException(archive.toString)
    if (Files.exists(absolute) && Files.isDirectory(absolute))
      throw FileSystemException(archive.toString, null, "Is a directory")
    val root = Files.createTempDirectory("quick-path-zipfs-")
    try {
      if (Files.exists(absolute) && Files.size(absolute) > 0) extract(absolute, root, encoding)
      new NativeZipFileSystem(absolute, encoding, compression, root)
    } catch {
      case error: Throwable =>
        deleteTree(root)
        throw error
    }
  }

  private def extract(archive: Path, root: Path, encoding: Charset): Unit =
    Using(new ZipInputStream(Files.newInputStream(archive), encoding)) { in =>
      var entry = in.getNextEntry
      while (entry != null) {
        val target = safeTarget(root, entry.getName)
        if (entry.isDirectory) Files.createDirectories(target)
        else {
          Option(target.getParent).foreach(Files.createDirectories(_))
          Files.copy(in, target, StandardCopyOption.REPLACE_EXISTING): Unit
        }
        if (entry.getTime >= 0)
          Files.setLastModifiedTime(target, java.nio.file.attribute.FileTime.fromMillis(entry.getTime))
        in.closeEntry()
        entry = in.getNextEntry
      }
    }.get

  private def safeTarget(root: Path, name: String): Path = {
    val relative = Paths.get(name.replace('\\', '/'))
    val target   = root.resolve(relative).normalize()
    if (relative.isAbsolute || !target.startsWith(root))
      throw InvalidPathException(name, "ZIP entry escapes the archive root")
    target
  }

  private def deleteTree(path: Path): Unit =
    if (Files.exists(path))
      Using(Files.walk(path)) { paths =>
        paths.sorted(java.util.Comparator.reverseOrder()).forEachOrdered(Files.deleteIfExists(_))
      }.get
}
