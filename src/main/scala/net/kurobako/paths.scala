package net.kurobako

import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.channels.FileChannel
import java.nio.channels.SeekableByteChannel
import java.nio.charset.Charset
import java.nio.charset.StandardCharsets
import java.nio.file.*
import java.nio.file.attribute.BasicFileAttributes
import java.nio.file.attribute.FileAttribute
import java.nio.file.attribute.FileTime
import java.time.Instant
import java.util.concurrent.atomic.AtomicLong
import scala.jdk.CollectionConverters.*
import scala.jdk.StreamConverters.*
import scala.util.Try
import scala.util.Using

object paths {

  private val tempCounter = AtomicLong(0L)

  private def copyPosixPermissionsIfPresent(source: Path, target: Path): Unit =
    if (
      source.getFileSystem.supportedFileAttributeViews().contains("posix") &&
      Files.isRegularFile(source, LinkOption.NOFOLLOW_LINKS)
    ) {
      val _ = Try(
        Files.setPosixFilePermissions(target, Files.getPosixFilePermissions(source, LinkOption.NOFOLLOW_LINKS))
      )
    }

  object extra {
    extension (bytes: Long) {

      /** Formats the numeric byte count as into a human-readable string representation (e.g. 42 MiB).
        *
        * If `si` is true, this uses the SI standard (base 1000, i.e. kB, MB, etc.) for unit calculation, otherwise, the
        * binary standard (base 1024, KiB, MiB, etc.) is used.
        */
      def humanReadableSize(si: Boolean = false): String = {
        if (bytes == 0) return "0 B"
        val base  = if (si) 1000 else 1024
        val units = if (si) Array("B", "kB", "MB", "GB", "TB", "PB", "EB", "ZB", "YB")
        else Array("B", "KiB", "MiB", "GiB", "TiB", "PiB", "EiB", "ZiB", "YiB")
        val size       = Math.abs(bytes.toDouble)
        val digitGroup = (Math.log10(size) / Math.log10(base)).toInt
        val sign       = if (bytes < 0) "-" else ""
        f"$sign${size / Math.pow(base, digitGroup)}%.1f ${units(digitGroup)}"
      }
    }
  }

  /** utility for creating temporary files and directories in the default temp location. */
  object temp {

    /** Creates a temp file with the given prefix and optional suffix. */
    inline def file(inline prefix: String, inline suffix: String = ""): Path = Files.createTempFile(prefix, suffix)

    /** Creates a temp directory with the given prefix. */
    inline def dir(inline prefix: String): Path = Files.createTempDirectory(prefix)
  }

  /** The current working directory path (`./`) as a `Path`. */
  val pwd: Path = Paths.get("./")

  extension (sc: StringContext) {
    inline def path(inline args: Any*): Path = Paths.get(sc.s(args*))
  }

  extension (s: String) {

    /** Builds a `Path` by joining this string with `that` using `Paths.get`. */
    inline infix def /(inline that: String): Path = Paths.get(s, that)
  }

  extension (fs: FileSystem) {

    /** Gets a `Path` in this filesystem from a string path. */
    inline infix def :/(inline that: String): Path = fs.getPath(that)

    /** Gets a `Path` in this filesystem from another path’s string representation. */
    inline infix def :/(inline that: Path): Path = fs.getPath(that.toString)

    /** Returns the root directories of this filesystem. */
    inline def roots: Iterable[Path] = fs.getRootDirectories.asScala

    /** Returns this filesystem’s separator string. */
    inline def separator: String = fs.getSeparator
  }

  extension (p: Path) {

    /** Retrieves the file system associated with the underlying path.
      */
    inline def fileSystem: FileSystem = p.getFileSystem

    /** Retrieves the file store associated with the given file path.
      */
    inline def fileStore: FileStore = platform.fileStore(p)

    /** Returns this path if it exists, otherwise its nearest existing ancestor, resolved to an absolute path. */
    def existingAncestor: Path = {
      val absolute = p.toAbsolutePath.normalize()
      Iterator.iterate(absolute)(_.getParent).takeWhile(_ != null).find(Files.exists(_)).getOrElse(absolute.getRoot)
    }

    /** Resolves `that` against this path. */
    inline infix def /(inline that: String): Path = p.resolve(that)

    /** Returns the file extension including the dot (e.g. `.txt`) if present.
      *
      * If `all = true`, the extension starts at the first dot (e.g. `.tar.gz`), otherwise at the last dot (e.g. `.gz`).
      */
    inline def extWithDot(inline all: Boolean): Option[String] = {
      val fileName = p.getFileName.toString
      (if (all) fileName.indexOf('.') else fileName.lastIndexOf('.')) match {
        case n if n != -1 && n < fileName.length - 1 => Some(fileName.substring(n))
        case _                                       => None
      }
    }

    /** Returns the file name without its extension.
      *
      * If `all = true`, strips from the first dot (e.g. `a` from `a.tar.gz`), otherwise from the last dot (e.g.
      * `a.tar`).
      */
    inline def nameWithoutExt(inline all: Boolean): String = {
      val fileName = p.getFileName.toString
      (if (all) fileName.indexOf('.') else fileName.lastIndexOf('.')) match {
        case n if n > 0 => fileName.substring(0, n)
        case _          => fileName
      }
    }

    /** Returns the file extension without the dot (e.g. `txt`), taken from the last dot, if present. */
    inline def ext: Option[String] = extWithDot(all = false).map(_.drop(1))

    /** Returns true if the extension (from the last dot) matches any of `exts`, ignoring case.
      *
      * The candidates may be given with or without the leading dot.
      */
    def hasExt(exts: String*): Boolean = ext.exists(e => exts.exists(_.stripPrefix(".").equalsIgnoreCase(e)))

    /** Returns the final path element as a string. */
    inline def name: String = p.getFileName.toString

    /** Returns a sibling path with the given file name. */
    def withName(name: String): Path = p.resolveSibling(name)

    /** Alias for `name`. */
    inline def fileName: String = name

    /** Returns the absolute version of this path. */
    inline def abs: Path = p.toAbsolutePath

    /** Returns the path segments as strings. */
    inline def segments: Iterable[String] = p.asScala.map(_.toString)

    /** Returns the parent path, or `None` if this path has no parent. */
    inline def parent: Option[Path] = Option(p.getParent)

    /** Returns the parent path, throwing if this path has no parent. */
    inline def parentUnsafe: Path = p.getParent match {
      case null => throw IOException(s"`$p` has no parent")
      case p    => p
    }

    /** Reads the last modified time as an `Instant`. */
    inline def modified(): Instant = Files.getLastModifiedTime(p).toInstant

    /** Sets the last modified time to the given `Instant`. */
    inline def modified(inline time: Instant): Unit = Files.setLastModifiedTime(p, FileTime.from(time)): Unit

    /** Lists entries of this directory, optionally recursively.
      *
      * If this path does not exist, throws `NoSuchFileException`, and if it is not a directory returns an empty vector.
      */
    def list[C](factory: collection.Factory[Path, C] = Vector, recursive: Boolean): C =
      if (!p.exists()) throw NoSuchFileException(p.toString)
      else if (Files.isDirectory(p)) {
        Using(if (recursive) Files.walk(p) else Files.list(p)) { s =>
          (if (recursive) s.filter(_ != p) else s).toScala(factory)
        }.get
      } else factory.newBuilder.result()

    /** Streams directory entries to `f`, optionally recursively, without accumulating a collection.
      *
      * If this path does not exist, throws `NoSuchFileException`, and if it is not a directory does nothing.
      */
    def listLazy[U](recursive: Boolean)(f: Path => U): Unit =
      if (!p.exists()) throw NoSuchFileException(p.toString)
      else if (Files.isDirectory(p)) {
        Using(if (recursive) Files.walk(p) else Files.list(p)) { s =>
          (if (recursive) s.filter(_ != p) else s).forEach(f(_): Unit)
        }.get
      }

    /** Reads the basic file attributes of this path. Symbolic links are followed unless `NOFOLLOW_LINKS` is given. */
    inline def attrs(inline options: LinkOption*): BasicFileAttributes =
      Files.readAttributes(p, classOf[BasicFileAttributes], options*)

    /** Streams entries below this directory together with their attributes, without accumulating a collection.
      *
      * Symbolic links are reported as links and never followed. If this path does not exist, throws
      * `NoSuchFileException`, and if it is not a directory does nothing.
      */
    def walkLazy[U](recursive: Boolean = true)(f: (Path, BasicFileAttributes) => U): Unit =
      listLazy(recursive)(entry => f(entry, entry.attrs(LinkOption.NOFOLLOW_LINKS)))

    /** Collects entries below this directory together with their attributes.
      *
      * See [[walkLazy]] for the traversal rules.
      */
    def walk[C](
        factory: collection.Factory[(Path, BasicFileAttributes), C] = Vector,
        recursive: Boolean = true
    ): C = {
      val builder = factory.newBuilder
      walkLazy(recursive)((entry, attributes) => builder += (entry, attributes))
      builder.result()
    }

    /** Opens this path as a JAR filesystem (a ZIP filesystem with a `jar:` URI). */
    def openJarFs(
        encoding: Charset = StandardCharsets.UTF_8,
        create: Boolean = false,
        posixAttrs: Boolean = false,
        compression: Boolean = true
    ): FileSystem = openZipFs(encoding, create, posixAttrs, compression)

    /** Opens this path as a ZIP filesystem.
      *
      * `create = true` creates the archive if missing, and `compression = false` stores entries without deflation.
      */
    def openZipFs(
        encoding: Charset = StandardCharsets.UTF_8,
        create: Boolean = false,
        posixAttrs: Boolean = false,
        compression: Boolean = true
    ): FileSystem = platform.openZipFs(p, encoding, create, posixAttrs, compression)

    /** Creates the file if it does not exist and returns this path.
      *
      * If `createDirs = true`, creates parent directories before creating the file.
      */
    inline def createFileIfNotExists(inline createDirs: Boolean = true): Path = {
      if (createDirs) Option(p.getParent).foreach(Files.createDirectories(_))
      try Files.createFile(p)
      catch {
        case error: FileAlreadyExistsException =>
          if (Files.isRegularFile(p)) p else throw error
      }
    }

    /** Creates the directory (and missing parents) if it does not exist and returns this path. */
    inline def createDirIfNotExists(): Path = Files.createDirectories(p)

    /** Creates this path’s parent directories if present, then returns this path. */
    inline def createParentIfMissing(): Path = p.getParent match {
      case null   => p
      case parent => Files.createDirectories(parent); p
    }

    /** Returns true if this path is a symbolic link, without following the link. */
    inline def isSymLink: Boolean = Files.isSymbolicLink(p)

    /** Reads the target stored in this symbolic link. The target may be relative or may not exist. */
    inline def readSymLink(): Path = Files.readSymbolicLink(p)

    /** Creates a symbolic link at this path and returns the link path.
      *
      * The target is stored exactly as supplied, and does not need to exist. Parent directories are created by default.
      */
    def createSymLink(target: Path, createDirs: Boolean = true): Path = {
      if (createDirs) Option(p.getParent).foreach(Files.createDirectories(_))
      Files.createSymbolicLink(p, target)
    }

    /** Creates a symbolic link using a target path in this path’s filesystem. */
    def createSymLink(target: String): Path = createSymLink(target, createDirs = true)

    /** Creates a symbolic link using a target path in this path’s filesystem. */
    def createSymLink(target: String, createDirs: Boolean): Path =
      createSymLink(p.getFileSystem.getPath(target), createDirs)

    /** Returns true if this path is a regular file. */
    inline def regularFile(inline options: LinkOption*): Boolean = Files.isRegularFile(p, options*)

    /** Returns true if this path is a directory. */
    inline def dir(inline options: LinkOption*): Boolean = Files.isDirectory(p, options*)

    /** Returns true if this path exists. */
    inline def exists(inline options: LinkOption*): Boolean = Files.exists(p, options*)

    /** Deletes this path if it exists and returns whether something was deleted.
      *
      * If this path is a directory, deletes the directory and all contents; unlike `clear()`, the directory itself is
      * removed.
      */
    def delete(options: LinkOption*): Boolean = {
      val effectiveOptions = options :+ LinkOption.NOFOLLOW_LINKS
      if (!Files.isDirectory(p, effectiveOptions*)) Files.deleteIfExists(p)
      else {
        Using(Files.walk(p)) { stream =>
          stream
            .sorted(java.util.Comparator.reverseOrder)
            .forEachOrdered(Files.deleteIfExists(_))
          true
        }.get
      }
    }

    /** Removes all contents of this directory but keeps the directory itself.
      *
      * Unlike `delete()`, this preserves `p` and only deletes descendants.
      */
    def clear(): Path = {
      if (Files.isDirectory(p, LinkOption.NOFOLLOW_LINKS)) {
        Using(Files.walk(p)) { stream =>
          stream
            .sorted(java.util.Comparator.reverseOrder())
            .filter(_ != p)
            .forEach(Files.delete(_))
        }.get
      } else if (!Files.exists(p, LinkOption.NOFOLLOW_LINKS)) throw NoSuchFileException(p.toString)
      p
    }

    /** Computes the total size in bytes of all regular files under this path.
      *
      * If `p` is a file, this is just its size; if it is a directory, this walks and sums recursively.
      */
    def sizeInBytes(): Long = Using(Files.walk(p)) { paths =>
      val iterator = paths.iterator()
      var total    = 0L
      while (iterator.hasNext) {
        val path = iterator.next()
        if (Files.isRegularFile(path)) total += Files.size(path)
      }
      total
    }.get

    /** Converts the size of a file (in bytes) into a human-readable string representation (e.g. 42 MiB).
      *
      * If `si` is true, this uses the SI standard (base 1000, i.e. kB, MB, etc.) for unit calculation, otherwise, the
      * binary standard (base 1024, KiB, MiB, etc.) is used.
      */
    inline def humanReadableSize(inline si: Boolean = false): String =
      extra.humanReadableSize(sizeInBytes())(si)

    /** Opens an `OutputStream` for this path. */
    inline def newOutputStream(inline options: OpenOption*): OutputStream = Files.newOutputStream(p, options*)

    /** Opens an `InputStream` for this path. */
    inline def newInputStream(inline options: OpenOption*): InputStream = Files.newInputStream(p, options*)

    /** Opens a `SeekableByteChannel` for this path. */
    inline def newByteChannel(inline options: OpenOption*): SeekableByteChannel = Files.newByteChannel(p, options*)

    /** Opens a `FileChannel` for this path. */
    inline def newFileChannel(inline options: OpenOption*): FileChannel = FileChannel.open(p, options*)

    /** Creates a temp file under this directory. */
    inline def newTempFile(inline prefix: String, inline suffix: String = ""): Path =
      Files.createTempFile(p, prefix, suffix)

    /** Creates a temp directory under this directory. */
    inline def newTempDir(inline prefix: String): Path = Files.createTempDirectory(p, prefix)

    /** Runs `f` with a managed `OutputStream` and returns the result as `Try`. */
    inline def outputStream[A](inline options: OpenOption*)(inline f: OutputStream => A): Try[A] =
      Using(Files.newOutputStream(p, options*))(f)

    /** Runs `f` with a managed `InputStream` and returns the result as `Try`. */
    inline def inputStream[A](inline options: OpenOption*)(inline f: InputStream => A): Try[A] =
      Using(Files.newInputStream(p, options*))(f)

    /** Runs `f` with a managed `SeekableByteChannel` and returns the result as `Try`. */
    inline def byteChannel[A](inline options: OpenOption*)(inline f: SeekableByteChannel => A): Try[A] =
      Using(Files.newByteChannel(p, options*))(f)

    /** Runs `f` with a managed `FileChannel` and returns the result as `Try`. */
    inline def fileChannel[A](inline options: OpenOption*)(inline f: FileChannel => A): Try[A] =
      Using(FileChannel.open(p, options*))(f)

    /** Runs `f` with a temporary file under this directory, the file is deleted after f completes */
    inline def tempFile[A](inline prefix: String, inline suffix: String = "")(f: Path => A): Try[A] =
      Using(newTempFile(prefix, suffix))(f)(using _.delete())

    /** Runs `f` with a temporary directory under this directory, the directory is deleted after f completes */
    inline def tempDir[A](inline prefix: String)(f: Path => A): Try[A] =
      Using(newTempDir(prefix))(f)(using _.delete())

    /** Builds `StandardCopyOption`s from common booleans for move/copy operations. */
    private inline def mkCopyOptions(
        inline replaceExisting: Boolean,
        inline copyAttributes: Boolean
    ): Seq[StandardCopyOption] =
      ((if (replaceExisting) Some(StandardCopyOption.REPLACE_EXISTING) else None) ++
        (if (copyAttributes) Some(StandardCopyOption.COPY_ATTRIBUTES) else None)).toSeq

    /** Moves this path to `that` and returns the destination path.
      *
      * Throws `NoSuchFileException` if this path does not exist, and `FileAlreadyExistsException` if `that` exists
      * unless `replaceExisting = true`. Works across filesystems (non-atomically).
      */
    def moveTo(that: Path, replaceExisting: Boolean = false): Path = {
      if (!p.exists(LinkOption.NOFOLLOW_LINKS))
        throw NoSuchFileException(p.toString, null, s"`$p`.moveTo(`$that`): source file does not exist")
      platform.move(p, that, replaceExisting)
    }

    /** Atomically renames this path onto `that` and returns `that`.
      *
      * Always replaces an existing regular file at `that` (matching OS `rename` semantics). Fails if the filesystem
      * cannot rename atomically, including across filesystems.
      */
    def atomicMoveTo(that: Path): Path = {
      if (!p.exists(LinkOption.NOFOLLOW_LINKS))
        throw NoSuchFileException(p.toString, null, s"`$p`.atomicMoveTo(`$that`): source file does not exist")
      platform.atomicMove(p, that)
    }

    /** Truncates this file to zero bytes and returns this path. Uses a writable channel by default. */
    inline def truncate(inline options: OpenOption*): Path = {
      val effectiveOptions = if (options.isEmpty) Seq[OpenOption](StandardOpenOption.WRITE) else options
      byteChannel(effectiveOptions*) { ch =>
        ch.truncate(0); p
      }.get
    }

    /** Reads the full file content as a string. */
    inline def readString(inline charset: Charset = StandardCharsets.UTF_8): String =
      String(Files.readAllBytes(p), charset)

    /** Reads the full file content as a string if this path is a regular file. */
    inline def maybeReadString(inline charset: Charset = StandardCharsets.UTF_8): Option[String] =
      if (Files.isRegularFile(p)) Some(String(Files.readAllBytes(p), charset)) else None

    /** Writes the string to this path, creating the file and truncating any existing content. */
    inline def writeString(inline content: String, inline charset: Charset = StandardCharsets.UTF_8): Path =
      Files.write(p, content.getBytes(charset), StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING)

    /** Appends the string to this path, creating the file if needed. */
    inline def appendString(inline content: String, inline charset: Charset = StandardCharsets.UTF_8): Path =
      Files.write(p, content.getBytes(charset), StandardOpenOption.CREATE, StandardOpenOption.APPEND)

    /** Reads all bytes from this path. */
    inline def read(): Array[Byte] = Files.readAllBytes(p)

    /** Reads all bytes if this path is a regular file. */
    inline def maybeRead(inline options: LinkOption*): Option[Array[Byte]] =
      if (Files.isRegularFile(p, options*)) Some(Files.readAllBytes(p)) else None

    /** Writes bytes to this path, creating the file and truncating any existing content. */
    inline def write(inline bytes: Array[Byte]): Path =
      Files.write(p, bytes, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING)

    /** Stages content in a temporary sibling file and atomically replaces this path if `f` returns normally.
      *
      * The temporary file is deleted if `f` throws or the commit fails. Parent directories must already exist (see
      * [[createParentIfMissing]]).
      */
    def writeAtomically[U](f: Path => U): Path =
      writeAtomically(sync = false, replaceExisting = true, tempPrefix = ".tmp-", stagingDir = None)(f)

    /** Stages content in a temporary sibling file and atomically commits it to this path if `f` returns normally.
      *
      * When `sync = true`, the staged file is fsynced before commit and the target's parent directory is fsynced
      * afterwards where supported. When `replaceExisting = false`, commits via an atomic hard link
      * (`Files.createLink`), throwing `FileAlreadyExistsException` if this path already exists without a TOCTOU race.
      *
      * `tempPrefix` names the temporary file and `stagingDir` overrides its directory (must be on the same filesystem).
      */
    def writeAtomically[U](
        sync: Boolean = false,
        replaceExisting: Boolean = true,
        tempPrefix: String = ".tmp-",
        stagingDir: Option[Path] = None
    )(f: Path => U): Path = {
      val absolute = p.toAbsolutePath.normalize()
      val parent   = Option(absolute.getParent).getOrElse(throw IOException(s"`$p` has no parent directory"))
      if (!replaceExisting && Files.exists(p, LinkOption.NOFOLLOW_LINKS))
        throw FileAlreadyExistsException(p.toString)
      val stageIn = stagingDir.getOrElse(parent)
      val name    = Option(p.getFileName).map(_.toString).getOrElse("file")
      val temp = Files.createTempFile(stageIn, s"$tempPrefix${name.take(48)}-${tempCounter.incrementAndGet()}-", ".tmp")
      try {
        copyPosixPermissionsIfPresent(p, temp)
        val _ = f(temp)
        if (sync) temp.sync(): Unit
        if (replaceExisting) platform.atomicMove(temp, p): Unit
        else Files.createLink(p, temp): Unit
        if (sync) platform.syncDir(parent)
        p
      } finally Files.deleteIfExists(temp): Unit
    }

    /** Appends bytes to this path, creating the file if needed. */
    inline def append(inline bytes: Array[Byte]): Path =
      Files.write(p, bytes, StandardOpenOption.CREATE, StandardOpenOption.APPEND)

    /** Copies contents of the path into `that` and returns the target root*, preserving directory structure when
      * copying directories.
      *
      * *For a version that copies this path to another, see [[copyTo()]]
      */
    def copyInto(that: Path, replaceExisting: Boolean = true, copyAttributes: Boolean = true): Path =
      Using(Files.walk(p)) { stream =>
        stream.forEach { source =>
          val destination =
            if (p == source) that
            else p.relativize(source).asScala.map(_.name).foldLeft(that)(_.resolve(_))
          if (Files.isDirectory(source)) Files.createDirectories(destination): Unit
          else {
            Option(destination.getParent).foreach(Files.createDirectories(_))
            Files.copy(
              source,
              destination,
              mkCopyOptions(replaceExisting = replaceExisting, copyAttributes = copyAttributes)*
            ): Unit
          }
        }
        that
      }.get

    /** Copies this path to `that` and returns the target root*, preserving directory structure when copying
      * directories.
      *
      * *If `that` is a directory, the target root becomes `that / p.name`, and existing entries can be overwritten via
      * `replaceExisting`.
      */
    def copyTo(that: Path, replaceExisting: Boolean = true, copyAttributes: Boolean = true): Path = copyInto(
      that = if (Files.isDirectory(that)) that.resolve(p.name) else that,
      replaceExisting = replaceExisting,
      copyAttributes = copyAttributes
    )

    /** Synchronises (i.e. fsync) the file or directory represented by this path by forcing any updates to be written to
      * the storage device. Uses a writable channel by default.
      */
    def sync(options: OpenOption*): Path = {
      val effectiveOptions = if (options.isEmpty) Seq[OpenOption](StandardOpenOption.WRITE) else options
      fileChannel(effectiveOptions*) { ch =>
        ch.force(true); p
      }.getOrElse {
        listLazy(recursive = true)(p => if (!p.dir()) fileChannel(effectiveOptions*)(ch => ch.force(true)))
        p
      }
    }

    /** Computes the MD5 digest as bytes. */
    inline def md5Bytes(bufferSize: Int = 1024 * 64): Array[Byte] = digestBytes("MD5", bufferSize)

    /** Computes the MD5 digest as lowercase hex. */
    inline def md5(bufferSize: Int = 1024 * 64): String = digest("MD5", bufferSize)

    /** Computes the SHA-256 digest as bytes. */
    inline def sha256Bytes(bufferSize: Int = 1024 * 64): Array[Byte] = digestBytes("SHA-256", bufferSize)

    /** Computes the SHA-256 digest as lowercase hex. */
    inline def sha256(bufferSize: Int = 1024 * 64): String = digest("SHA-256", bufferSize)

    /** Computes the SHA-1 digest as bytes. */
    inline def sha1Bytes(bufferSize: Int = 1024 * 64): Array[Byte] = digestBytes("SHA-1", bufferSize)

    /** Computes the SHA-1 digest as lowercase hex. */
    inline def sha1(bufferSize: Int = 1024 * 64): String = digest("SHA-1", bufferSize)

    /** Computes the SHA-512 digest as bytes. */
    inline def sha512Bytes(bufferSize: Int = 1024 * 64): Array[Byte] = digestBytes("SHA-512", bufferSize)

    /** Computes the SHA-512 digest as lowercase hex. */
    inline def sha512(bufferSize: Int = 1024 * 64): String = digest("SHA-512", bufferSize)

    /** Computes a message digest over this path’s bytes.
      *
      * This reads the file sequentially using a buffer and returns the raw digest bytes.
      */
    def digestBytes(algorithm: String, bufferSize: Int = 1024 * 64): Array[Byte] =
      if (bufferSize <= 0) throw IllegalArgumentException("bufferSize must be positive")
      else inputStream()(platform.digestBytes(_, algorithm, bufferSize)).get

    /** Computes a message digest and returns it as lowercase hex. */
    def digest(algorithm: String, bufferSize: Int = 1024 * 64): String =
      digestBytes(algorithm, bufferSize).iterator.map(b => f"${b & 0xff}%02x").mkString
  }
}
