package tests

import java.io.*
import java.nio.charset.StandardCharsets
import java.nio.file.*
import java.nio.file.attribute.PosixFilePermission
import java.nio.file.attribute.PosixFilePermissions
import java.time.Instant
import java.util.EnumSet
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import scala.jdk.CollectionConverters.*
import scala.util.Using

import munit.FunSuite
import net.kurobako.paths.extra.*
import net.kurobako.paths.{humanReadableSize as _, *}

trait PathsTestSuite extends FunSuite {

  protected def withRoot[A](f: Path => A): A

  private def mkZip(p: Path, entries: (String, Array[Byte])*): Unit =
    Using(new ZipOutputStream(Files.newOutputStream(
      p,
      StandardOpenOption.CREATE,
      StandardOpenOption.TRUNCATE_EXISTING
    ))) { zos =>
      entries.foreach { (name, bytes) =>
        zos.putNextEntry(new ZipEntry(name))
        zos.write(bytes)
        zos.closeEntry()
      }
    }.get

  test("FileSystem extensions: roots, separator") {
    withRoot { root =>
      val fs = root.getFileSystem
      assert(fs.roots.nonEmpty)
      assertEquals(fs.separator, "/")
    }
  }

  test("String / String -> Path") {
    val p = "a" / "b"
    assertEquals(p, Paths.get("a", "b"))
    assertEquals(p.toString, Paths.get("a", "b").toString)

    val segment = "b"
    assertEquals(path"a/$segment", Paths.get("a", "b"))
  }

  test("FileSystem :/ String -> Path") {
    withRoot { root =>
      val fs = root.getFileSystem

      val p2 = fs.getPath("x", "y", "z")

      val p0 = fs :/ "x" / "y" / "z"
      assertEquals(p0, p2)
      assert(!p0.isAbsolute)

      val p1 = fs :/ "x/y/z"
      assertEquals(p1, p2)
      assert(!p1.isAbsolute)

      val abs = fs :/ "/abs/path"
      assert(abs.isAbsolute)
    }
  }

  test("FileSystem :/ integrates with Path extensions (scoped)") {
    withRoot { root =>
      val p = root.resolve("dir/file.txt")
      val f = p.createFileIfNotExists(createDirs = true)
      assertEquals(f.name, "file.txt")
      assertEquals(f.parent.map(_.toString), Some((root / "dir").toString))
      assert(f.exists())
    }
  }

  test("Path basics: /, name, abs, segments, parent") {
    withRoot { root =>
      val p = root / "a" / "b" / "c.txt"
      p.createParentIfMissing()

      assertEquals(p.name, "c.txt")
      assertEquals(p.fileName, "c.txt")
      assert(p.abs.isAbsolute)
      assertEquals(p.segments.toVector.takeRight(3), Vector("a", "b", "c.txt"))
      assertEquals(p.parent.map(_.name), Some("b"))

      intercept[IOException](root.getFileSystem.getPath("/").parentUnsafe)
    }
  }

  test("Path fileSystem/fileStore") {
    withRoot { root =>
      assertEquals(root.fileSystem, root.getFileSystem)
      val store = root.fileStore
      assert(store.name().nonEmpty)
      assert(store.getTotalSpace() > 0L)
      assert(store.getUsableSpace() >= 0L)
      assert(store.getUnallocatedSpace() >= 0L)
    }
  }

  test("Extensions: extWithDot, nameWithoutExt") {
    withRoot { root =>
      val p = root / "x" / "a.tar.gz"
      p.createParentIfMissing()
      assertEquals(p.extWithDot(all = false), Some(".gz"))
      assertEquals(p.extWithDot(all = true), Some(".tar.gz"))
      assertEquals(p.nameWithoutExt(all = false), "a.tar")
      assertEquals(p.nameWithoutExt(all = true), "a")

      val q = root / "x" / "Makefile"
      assertEquals(q.extWithDot(all = true), None)
      assertEquals(q.nameWithoutExt(all = false), "Makefile")
    }
  }

  test("Create helpers: createParentIfMissing, createDirIfNotExists, createFileIfNotExists") {
    withRoot { root =>
      val f = root / "p" / "q" / "r" / "file.txt"
      f.createParentIfMissing()
      assert(Files.isDirectory(root / "p" / "q" / "r"))

      val d = (root / "p" / "q" / "r").createDirIfNotExists()
      assert(d.dir())

      val created = f.createFileIfNotExists(createDirs = true)
      assert(created.regularFile())
      val created2 = f.createFileIfNotExists(createDirs = true)
      assert(created2.regularFile())
    }
  }

  test("Create helpers reject an existing path of the wrong kind") {
    withRoot { root =>
      val directory = (root / "existing-dir").createDirIfNotExists()
      intercept[FileAlreadyExistsException](directory.createFileIfNotExists())

      val file = (root / "existing-file").writeString("content")
      intercept[FileAlreadyExistsException](file.createDirIfNotExists())
    }
  }

  test("exists/dir/regularFile") {
    withRoot { root =>
      val d = (root / "d").createDirIfNotExists()
      val f = (d / "f").createFileIfNotExists()
      assert(d.exists())
      assert(d.dir())
      assert(!d.regularFile())
      assert(f.exists())
      assert(f.regularFile())
      assert(!f.dir())
    }
  }

  test("modified get/set") {
    withRoot { root =>
      val f = (root / "t" / "m.txt").createFileIfNotExists(createDirs = true)
      val t = Instant.parse("2020-01-02T03:04:05Z")
      f.modified(t)
      assertEquals(f.modified(), t)
    }
  }

  test("read/write/append string + bytes; maybeRead/maybeReadString") {
    withRoot { root =>
      val f = (root / "io" / "a.txt").createFileIfNotExists(createDirs = true)
      f.writeString("hello", StandardCharsets.UTF_8)
      assertEquals(f.readString(), "hello")
      f.appendString(" world")
      assertEquals(f.readString(), "hello world")
      assertEquals(f.maybeReadString(), Some("hello world"))

      val b = Array[Byte](1, 2, 3)
      f.write(b)
      assertEquals(f.read().toVector, b.toVector)
      f.append(b)
      assertEquals(f.read().toVector, Vector[Byte](1, 2, 3, 1, 2, 3))
      assertEquals(f.maybeRead().map(_.toVector), Some(Vector[Byte](1, 2, 3, 1, 2, 3)))

      assertEquals((root / "missing").maybeReadString(), None)
      assertEquals((root / "missing").maybeRead(), None)
    }
  }

  test("writeAtomically replaces complete contents and returns target path") {
    withRoot { root =>
      val f = (root / "atomic" / "x").createParentIfMissing()
      assertEquals(f.writeAtomically(_.writeString("first")), f)
      assertEquals(f.readString(), "first")

      assertEquals(f.writeAtomically(_.write(Array[Byte](1, 2, 3))), f)
      assertEquals(f.read().toVector, Vector[Byte](1, 2, 3))
      assertEquals((root / "atomic").list(recursive = false).map(_.name).toSet, Set("x"))
    }
  }

  test("writeAtomically fails if parent directory does not exist") {
    withRoot { root =>
      val f = root / "missing" / "x"
      intercept[NoSuchFileException](f.writeAtomically(_.writeString("nope")))
      assert(!f.exists())
    }
  }

  test("writeAtomically leaves target untouched and removes temp on failure") {
    withRoot { root =>
      val existing = (root / "existing.txt").writeString("OLD")
      intercept[RuntimeException] {
        existing.writeAtomically { tmp =>
          tmp.writeString("PARTIAL")
          throw RuntimeException("boom")
        }
      }
      assertEquals(existing.readString(), "OLD")
      assertEquals(root.list(recursive = false).map(_.name).toSet, Set("existing.txt"))

      val fresh = root / "fresh.txt"
      intercept[RuntimeException] {
        fresh.writeAtomically { tmp =>
          tmp.writeString("PARTIAL")
          throw RuntimeException("boom")
        }
      }
      assert(!fresh.exists())
      assertEquals(root.list(recursive = false).map(_.name).toSet, Set("existing.txt"))
    }
  }

  test("writeAtomically honours tempPrefix, stagingDir, and sync") {
    withRoot { root =>
      val target  = root / "out.txt"
      val staging = (root / "stage").createDirIfNotExists()
      var seen    = Option.empty[Path]

      val out = target.writeAtomically(sync = true, tempPrefix = ".custom-", stagingDir = Some(staging)) { tmp =>
        seen = Some(tmp)
        assert(tmp.name.startsWith(".custom-out.txt-"))
        assert(tmp.name.endsWith(".tmp"))
        assertEquals(tmp.getParent, staging)
        assertEquals(root.list(recursive = false).map(_.name).toSet, Set("stage"))
        tmp.writeString("staged")
      }

      assertEquals(out, target)
      assertEquals(target.readString(), "staged")
      assert(seen.forall(!_.exists()))
      assertEquals(staging.list(recursive = false), Vector.empty)
    }
  }

  test("writeAtomically with replaceExisting=false fails without calling f or clobbering target") {
    withRoot { root =>
      val target = (root / "kept.txt").writeString("OLD")
      var called = false
      intercept[FileAlreadyExistsException] {
        target.writeAtomically(replaceExisting = false) { tmp =>
          called = true
          tmp.writeString("NEW")
        }
      }
      assert(!called)
      assertEquals(target.readString(), "OLD")
      assertEquals(root.list(recursive = false).map(_.name).toSet, Set("kept.txt"))

      val fresh = root / "created.txt"
      assertEquals(fresh.writeAtomically(replaceExisting = false)(_.writeString("CREATED")), fresh)
      assertEquals(fresh.readString(), "CREATED")
      assertEquals(root.list(recursive = false).map(_.name).toSet, Set("kept.txt", "created.txt"))
    }
  }

  test("writeAtomically preserves POSIX permissions when replacing an existing file") {
    withRoot { root =>
      if (root.fileSystem.supportedFileAttributeViews().contains("posix")) {
        val target = (root / "perms.txt").writeString("v1")
        val mode   = EnumSet.of(
          PosixFilePermission.OWNER_READ,
          PosixFilePermission.OWNER_WRITE,
          PosixFilePermission.OWNER_EXECUTE,
          PosixFilePermission.GROUP_READ
        )
        Files.setPosixFilePermissions(target, mode)

        target.writeAtomically(_.writeString("v2"))
        assertEquals(target.readString(), "v2")
        assertEquals(Files.getPosixFilePermissions(target).asScala.toSet, mode.asScala.toSet)
        assertEquals(PosixFilePermissions.toString(Files.getPosixFilePermissions(target)), "rwxr-----")
      }
    }
  }

  test("writeAtomically: concurrent readers never observe missing or torn files") {
    withRoot { root =>
      val size   = 64 * 1024
      val bytesA = Array.fill[Byte](size)('A'.toByte)
      val bytesB = Array.fill[Byte](size)('B'.toByte)
      val target = (root / "concurrent.bin").write(bytesA)

      val done    = AtomicBoolean(false)
      val reads   = AtomicInteger(0)
      val failure = AtomicReference[Option[String]](None)

      val readers = (0 until 3).map { _ =>
        val t = Thread { () =>
          while (!done.get() && failure.get().isEmpty)
            try {
              val got = target.read()
              reads.incrementAndGet(): Unit
              if (got.length != size) failure.compareAndSet(None, Some(s"torn length: ${got.length}")): Unit
              else {
                val first = got(0)
                if (first != 'A'.toByte && first != 'B'.toByte)
                  failure.compareAndSet(None, Some(s"unexpected byte: $first")): Unit
                else {
                  var i = 1
                  while (i < size)
                    if (got(i) != first) {
                      failure.compareAndSet(None, Some(s"mixed bytes at $i")): Unit
                      i = size
                    } else i += 1
                }
              }
            } catch {
              case e: Throwable =>
                failure.compareAndSet(None, Some(s"reader threw ${e.getClass.getName}: ${e.getMessage}")): Unit
            }
        }
        t.start()
        t
      }

      try {
        var i = 0
        while (i < 120 && failure.get().isEmpty) {
          target.writeAtomically(_.write(if (i % 2 == 0) bytesB else bytesA))
          i += 1
        }
      } finally {
        done.set(true)
        readers.foreach(_.join())
      }

      assertEquals(failure.get(), None)
      assert(reads.get() > 0)
      assertEquals(root.list(recursive = false).map(_.name).toSet, Set("concurrent.bin"))
    }
  }

  test("writeAtomically(replaceExisting = false): exactly one concurrent writer wins without TOCTOU") {
    withRoot { root =>
      val threads = 6
      for (round <- 0 until 25) {
        val dir     = (root / s"race-$round").createDirIfNotExists()
        val target  = dir / "once.txt"
        val ready   = CountDownLatch(threads)
        val go      = CountDownLatch(1)
        val wins    = AtomicInteger(0)
        val winner  = AtomicReference[String]("")
        val exists  = AtomicInteger(0)
        val failure = AtomicReference[Option[Throwable]](None)

        val workers = (0 until threads).map { id =>
          val t = Thread { () =>
            ready.countDown()
            go.await()
            try {
              target.writeAtomically(replaceExisting = false)(_.writeString(s"winner-$id"))
              wins.incrementAndGet(): Unit
              winner.set(s"winner-$id")
            } catch {
              case _: FileAlreadyExistsException => exists.incrementAndGet(): Unit
              case e: Throwable                  => failure.compareAndSet(None, Some(e)): Unit
            }
          }
          t.start()
          t
        }

        ready.await()
        go.countDown()
        workers.foreach(_.join())

        failure.get().foreach(throw _)
        assertEquals(wins.get(), 1)
        assertEquals(exists.get(), threads - 1)
        assertEquals(target.readString(), winner.get())
        assertEquals(dir.list(recursive = false).map(_.name).toSet, Set("once.txt"))
      }
    }
  }

  test("streams/channels helpers") {
    withRoot { root =>
      val f = (root / "ch" / "x.bin").createFileIfNotExists(createDirs = true)
      f.outputStream()(os => os.write(Array[Byte](7, 8, 9))).get
      val got = f.inputStream()(is => is.readAllBytes()).get
      assertEquals(got.toVector, Vector[Byte](7, 8, 9))

      f.byteChannel(StandardOpenOption.READ)(ch => assertEquals(ch.size(), 3L)).get
      f.fileChannel(StandardOpenOption.READ)(ch => assertEquals(ch.size(), 3L)).get
    }
  }

  test("truncate") {
    withRoot { root =>
      val f = (root / "tr" / "t").createFileIfNotExists(createDirs = true)
      f.writeString("abc")
      f.truncate()
      assertEquals(Files.size(f), 0L)
      assertEquals(f.readString(), "")
    }
  }

  test("sync defaults to a writable channel for files") {
    withRoot { root =>
      val f = (root / "sync" / "x").createParentIfMissing().writeString("content").sync()
      assertEquals(f.readString(), "content")
    }
  }

  test("list / list(recursive) / listLazy") {
    withRoot { root =>
      val dir = (root / "L").createDirIfNotExists()
      val _   = (dir / "a.txt").createFileIfNotExists()
      val sub = (dir / "sub").createDirIfNotExists()
      val _   = (sub / "b.txt").createFileIfNotExists()

      assertEquals(dir.list(recursive = false).map(_.name).toSet, Set("a.txt", "sub"))
      assertEquals(dir.list(recursive = true).map(_.name).toSet, Set("a.txt", "sub", "b.txt"))

      val buf = scala.collection.mutable.ArrayBuffer.empty[String]
      dir.listLazy(recursive = true)(p => buf += p.name)
      assertEquals(buf.toSet, Set("a.txt", "sub", "b.txt"))

      intercept[NoSuchFileException]((root / "nope").list(recursive = false))
    }
  }

  test("delete (file + directory tree) and clear") {
    withRoot { root =>
      val d = (root / "D").createDirIfNotExists()
      val f = (d / "f").createFileIfNotExists()
      assertEquals(f.delete(), true)
      assertEquals(f.exists(), false)
      assertEquals(f.delete(), false)

      val tree = (root / "T").createDirIfNotExists()
      (tree / "a").createFileIfNotExists()
      val sub = (tree / "sub").createDirIfNotExists()
      (sub / "b").createFileIfNotExists()

      assertEquals(tree.clear(), tree)
      assert(tree.exists() && tree.dir())
      assertEquals(tree.list(recursive = false).isEmpty, true)

      (tree / "x").createFileIfNotExists()
      assertEquals(tree.delete(), true)
      assertEquals(tree.delete(), false)
      assertEquals(tree.exists(), false)
    }
  }

  test("delete and clear never follow a root directory symlink") {
    withRoot { root =>
      val target = (root / "symlink-target").createDirIfNotExists()
      (target / "keep.txt").writeString("keep")
      val link = root / "symlink-delete"
      link.createSymLink(target.getFileName)

      assert(link.isSymLink)
      assertEquals(link.readSymLink(), target.getFileName)
      assertEquals(link.delete(), true)
      assert(!Files.exists(link, LinkOption.NOFOLLOW_LINKS))
      assertEquals((target / "keep.txt").readString(), "keep")

      val clearTarget = (root / "symlink-clear-target").createDirIfNotExists()
      (clearTarget / "keep.txt").writeString("keep")
      val clearLink = root / "symlink-clear"
      clearLink.createSymLink(clearTarget.getFileName.toString)

      assertEquals(clearLink.clear(), clearLink)
      assert(clearLink.isSymLink)
      assertEquals((clearTarget / "keep.txt").readString(), "keep")

      val nestedTarget = (root / "nested-symlink-target").createDirIfNotExists()
      (nestedTarget / "keep.txt").writeString("keep")
      val tree = (root / "tree-with-symlink").createDirIfNotExists()
      (tree / "external").createSymLink(nestedTarget.getFileName)

      assertEquals(tree.delete(), true)
      assertEquals((nestedTarget / "keep.txt").readString(), "keep")
    }
  }

  test("symbolic-link helpers preserve relative targets and allow dangling links") {
    withRoot { root =>
      val links    = (root / "links").createDirIfNotExists()
      val target   = (links / "target.txt").writeString("target")
      val relative = links / "relative.txt"
      relative.createSymLink(target.getFileName)

      assert(relative.isSymLink)
      assertEquals(relative.readSymLink(), target.getFileName)
      assertEquals(relative.readString(), "target")

      val dangling = root / "links" / "dangling.txt"
      val missing  = root / "missing.txt"
      dangling.createSymLink(missing.toString)

      assert(dangling.isSymLink)
      assert(!dangling.exists())
      assert(dangling.exists(LinkOption.NOFOLLOW_LINKS))
      assertEquals(dangling.readSymLink(), missing)
    }
  }

  test("sizeInBytes") {
    withRoot { root =>
      val d = (root / "S").createDirIfNotExists()
      (d / "a").write(Array.fill(3)(1.toByte))
      (d / "b").write(Array.fill(5)(2.toByte))
      assertEquals(d.sizeInBytes(), 8L)
    }
  }

  test("human-readable sizes use binary and SI units") {
    assertEquals(0L.humanReadableSize(), "0 B")
    assertEquals(1024L.humanReadableSize(), "1.0 KiB")
    assertEquals(1000L.humanReadableSize(si = true), "1.0 kB")
    assertEquals((-1L).humanReadableSize(), "-1.0 B")
    assertEquals((-1024L).humanReadableSize(), "-1.0 KiB")
    assertEquals((-1000L).humanReadableSize(si = true), "-1.0 kB")
    assertEquals(Long.MinValue.humanReadableSize(), "-8.0 EiB")
    assertEquals(Long.MinValue.humanReadableSize(si = true), "-9.2 EB")
  }

  test("copyTo: directory tree preserves structure and contents") {
    withRoot { root =>
      val src = (root / "tree" / "src").createDirIfNotExists()
      (src / "a.txt").writeString("A")
      val sub = (src / "sub").createDirIfNotExists()
      (sub / "b.txt").writeString("BB")
      val deep = (sub / "deep").createDirIfNotExists()
      (deep / "c.bin").write(Array[Byte](1, 2, 3))

      val dst = (root / "tree" / "dst").createDirIfNotExists()
      src.copyTo(dst)

      val copied = dst / "src"
      assertEquals((copied / "a.txt").readString(), "A")
      assertEquals((copied / "sub" / "b.txt").readString(), "BB")
      assertEquals((copied / "sub" / "deep" / "c.bin").read().toVector, Vector[Byte](1, 2, 3))
    }
  }

  test("copyTo: file -> directory uses source name; replaceExisting toggles behaviour") {
    withRoot { root =>
      val src = (root / "c" / "a.txt").createFileIfNotExists(createDirs = true).writeString("NEW")
      val dst = (root / "c-dst").createDirIfNotExists()
      (dst / "a.txt").writeString("OLD")

      src.copyTo(dst, replaceExisting = true, copyAttributes = true)
      assertEquals((dst / "a.txt").readString(), "NEW")

      (dst / "a.txt").writeString("OLD2")
      intercept[FileAlreadyExistsException] {
        src.copyTo(dst, replaceExisting = false, copyAttributes = true)
      }
      assertEquals((dst / "a.txt").readString(), "OLD2")
    }
  }

  test("copyTo: directory into a file path copies onto that path (no extra 'src' layer)") {
    withRoot { root =>
      val src = (root / "tree2" / "src").createDirIfNotExists()
      (src / "x.txt").writeString("X")

      val dstFilePath = root / "tree2" / "copied-here"
      src.copyTo(dstFilePath)

      assertEquals((dstFilePath / "x.txt").readString(), "X")
      assert((root / "tree2" / "src" / "x.txt").toString.nonEmpty)
    }
  }

  test("copyTo: fails if a file blocks a required directory path") {
    withRoot { root =>
      val src = (root / "tree3" / "src").createDirIfNotExists()
      (src / "x.txt").writeString("X")

      val dst         = (root / "tree3" / "dst").createDirIfNotExists()
      val conflicting = (dst / "src").createFileIfNotExists(createDirs = true).writeString("conflict")

      intercept[FileSystemException] {
        src.copyTo(dst, replaceExisting = true, copyAttributes = true)
      }
      assertEquals(conflicting.readString(), "conflict")
    }
  }

  test("moveTo: replaceExisting=false fails if target exists") {
    withRoot { root =>
      val d   = (root / "mv2").createDirIfNotExists()
      val src = (d / "src.txt").writeString("SRC")
      val dst = (d / "dst.txt").writeString("DST")

      intercept[FileAlreadyExistsException] {
        src.moveTo(dst, replaceExisting = false)
      }
      assertEquals(src.readString(), "SRC")
      assertEquals(dst.readString(), "DST")
    }
  }

  test("moveTo: replaces existing when replaceExisting=true") {
    withRoot { root =>
      val d   = (root / "mv").createDirIfNotExists()
      val src = (d / "a.txt").writeString("new")
      val dst = (d / "b.txt").writeString("old")

      src.moveTo(dst, replaceExisting = true)
      assert(!src.exists())
      assertEquals(dst.readString(), "new")
    }
  }

  test("digests (known vectors)") {
    withRoot { root =>
      val f = (root / "hash" / "x").createFileIfNotExists(createDirs = true)
      f.writeString("abc")

      assertEquals(f.md5(), "900150983cd24fb0d6963f7d28e17f72")
      assertEquals(f.sha1(), "a9993e364706816aba3e25717850c26c9cd0d89d")
      assertEquals(f.sha256(), "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad")
      assertEquals(
        f.sha512(),
        "ddaf35a193617abacc417349ae20413112e6fa4e89a97ea20a9eeee64b55d39a2192992a274fc1a836ba3c23a3feebbd454d4423643ce80e2a9ac94fa54ca49f"
      )
      intercept[IllegalArgumentException](f.md5(0))
      intercept[IllegalArgumentException](f.sha256(-1))
    }
  }

  test("digests stream across buffer and block boundaries") {
    withRoot { root =>
      val f = (root / "hash" / "million-a").createFileIfNotExists(createDirs = true)
      f.write(Array.fill(1_000_000)('a'.toByte))

      assertEquals(f.md5(113), "7707d6ae4e027c70eea2a935c2296f21")
      assertEquals(f.sha1(113), "34aa973cd4c4daa4f61eeb2bdbad27316534016f")
      assertEquals(f.sha256(113), "cdc76e5c9914fb9281a1c7e284d73e67f1809a48a497200e046d39ccc7112cd0")
      assertEquals(
        f.sha512(113),
        "e718483d0ce769644e2e42c7bc15b4638e1f98b13b2044285632a803afa973ebde0ff244877ea60a4cb0432ce577c31beb009c5c2c49aa2e4eadb217ad8cc09b"
      )
    }
  }

  test("openZipFs/openJarFs (exercise jar: provider; uses temp file in this root)") {
    withRoot { root =>
      val zip = (root / "zips" / "t.zip").createFileIfNotExists(createDirs = true)
      mkZip(zip, "seed.txt" -> "seed".getBytes(StandardCharsets.UTF_8))

      val fs1 = zip.openZipFs(create = false)
      try {
        val r = fs1.roots.head
        assertEquals((r / "seed.txt").readString(), "seed")
        (r / "new.txt").writeString("ok")
      } finally fs1.close()

      val fs2 = zip.openJarFs(create = false)
      try {
        val r = fs2.roots.head
        assertEquals((r / "new.txt").readString(), "ok")
      } finally fs2.close()

      val created = root / "zips" / "created.zip"
      Using(created.openZipFs(create = true)) { fs =>
        (fs.roots.head / "created.txt").writeString("created")
      }.get
      val createdContent =
        Using(created.openZipFs(create = false))(_.roots.head.resolve("created.txt").readString()).get
      assertEquals(createdContent, "created")
    }
  }

  test("Path.newTempFile creates file under the directory") {
    withRoot { root =>
      val base = (root / "tmp-base").createDirIfNotExists()
      val f    = base.newTempFile("pfx-", ".bin")

      assert(f.exists())
      assert(f.regularFile())
      assertEquals(f.parent, Some(base))
      assert(f.name.startsWith("pfx-"))
      assert(f.name.endsWith(".bin"))
    }
  }

  test("Path.newTempDir creates directory under the directory") {
    withRoot { root =>
      val base = (root / "tmp-base").createDirIfNotExists()
      val d    = base.newTempDir("sub-")

      assert(d.exists())
      assert(d.dir())
      assertEquals(d.parent, Some(base))
      assert(d.name.startsWith("sub-"))
    }
  }

  test("Path.tempFile creates file under the directory") {
    withRoot { root =>
      val base    = (root / "tmp-base").createDirIfNotExists()
      val deleted = base.tempFile("pfx-", ".bin") { f =>
        assert(f.exists())
        assert(f.regularFile())
        assertEquals(f.parent, Some(base))
        assert(f.name.startsWith("pfx-"))
        assert(f.name.endsWith(".bin"))
        f
      }.get
      assert(!deleted.exists())

    }
  }

  test("Path.tempDir creates directory under the directory") {
    withRoot { root =>
      val base    = (root / "tmp-base").createDirIfNotExists()
      val deleted = base.tempDir("sub-") { d =>
        assert(d.exists())
        assert(d.dir())
        assertEquals(d.parent, Some(base))
        assert(d.name.startsWith("sub-"))
        d
      }.get
      assert(!deleted.exists())
    }
  }

  test("existingAncestor finds the nearest existing path") {
    withRoot { root =>
      val dir = (root / "a").createDirIfNotExists()
      assertEquals(dir.existingAncestor, dir.toAbsolutePath.normalize())
      assertEquals((dir / "x" / "y").existingAncestor, dir.toAbsolutePath.normalize())
    }
  }

  test("ext, hasExt, withName") {
    withRoot { root =>
      val p = root / "dir" / "Photo.v2.JPG"
      assertEquals(p.ext, Some("JPG"))
      assertEquals((root / "noext").ext, None)
      assertEquals((root / "trailing.").ext, None)
      assert(p.hasExt("jpg"))
      assert(p.hasExt(".png", ".jpg"))
      assert(!p.hasExt("png", "v2"))
      assert(!(root / "noext").hasExt("jpg"))

      assertEquals(p.withName("x.txt"), root / "dir" / "x.txt")
    }
  }

  test("attrs, walk and walkLazy report entries with attributes") {
    withRoot { root =>
      val dir = (root / "W").createDirIfNotExists()
      val _   = (dir / "a.txt").writeString("12345")
      val sub = (dir / "sub").createDirIfNotExists()
      val _   = (sub / "b.txt").writeString("xy")

      val shallow = dir.walk(recursive = false).map((p, a) => p.name -> (a.isDirectory, a.size)).toMap
      assertEquals(shallow.keySet, Set("a.txt", "sub"))
      assertEquals(shallow("a.txt"), (false, 5L))
      assertEquals(shallow("sub")._1, true)

      val deep = dir.walk().map((p, a) => p.name -> a.isRegularFile).toMap
      assertEquals(deep, Map("a.txt" -> true, "sub" -> false, "b.txt" -> true))

      val buf = scala.collection.mutable.ArrayBuffer.empty[String]
      dir.walkLazy()((p, a) => if (a.isRegularFile) buf += p.name)
      assertEquals(buf.toSet, Set("a.txt", "b.txt"))

      assertEquals((dir / "a.txt").attrs().size, 5L)
      intercept[NoSuchFileException]((root / "nope").walk())
      assertEquals((dir / "a.txt").walk(), Vector.empty)
    }
  }

  test("walk reports symbolic links as links and does not follow them") {
    withRoot { root =>
      val dir    = (root / "WL").createDirIfNotExists()
      val target = (dir / "target").createDirIfNotExists()
      val _      = (target / "inner.txt").writeString("i")
      val link   = (dir / "link").createSymLink(target)

      val entries = dir.walk().map((p, a) => p.name -> a.isSymbolicLink).toMap
      assertEquals(entries.get("link"), Some(true))
      assertEquals(entries.get("target"), Some(false))
      assertEquals(entries.count((n, _) => n == "inner.txt"), 1)
      assert(link.isSymLink)
    }
  }

  test("moveTo: defaults never replace an existing target") {
    withRoot { root =>
      val d   = (root / "mvd").createDirIfNotExists()
      val src = (d / "src.txt").writeString("SRC")
      val dst = (d / "dst.txt").writeString("DST")

      intercept[FileAlreadyExistsException](src.moveTo(dst))
      assertEquals(src.readString(), "SRC")
      assertEquals(dst.readString(), "DST")
    }
  }

  test("atomicMoveTo: renames files and replaces existing target") {
    withRoot { root =>
      val d   = (root / "mva").createDirIfNotExists()
      val src = (d / "src.txt").writeString("SRC")
      val dst = (d / "dst.txt").writeString("DST")

      assertEquals(src.atomicMoveTo(dst), dst)
      assert(!src.exists())
      assertEquals(dst.readString(), "SRC")

      intercept[NoSuchFileException]((d / "missing.txt").atomicMoveTo(dst))
    }
  }

  test("atomicMoveTo: moves directories by rename") {
    withRoot { root =>
      val src = (root / "srcdir").createDirIfNotExists()
      val _   = (src / "f.txt").writeString("f")
      val dst = root / "dstdir"
      assertEquals(src.atomicMoveTo(dst), dst)
      assertEquals((dst / "f.txt").readString(), "f")
      assert(!src.exists())
    }
  }

  test("atomicMoveTo: concurrent readers never observe missing or torn files") {
    withRoot { root =>
      val size   = 64 * 1024
      val bytesA = Array.fill[Byte](size)('X'.toByte)
      val bytesB = Array.fill[Byte](size)('Y'.toByte)
      val target = (root / "mv-concurrent.bin").write(bytesA)

      val done    = AtomicBoolean(false)
      val reads   = AtomicInteger(0)
      val failure = AtomicReference[Option[String]](None)

      val reader = Thread { () =>
        while (!done.get() && failure.get().isEmpty)
          try {
            val got = target.read()
            reads.incrementAndGet(): Unit
            if (got.length != size || got.exists(_ != got(0)))
              failure.compareAndSet(None, Some(s"torn read of length ${got.length}")): Unit
          } catch {
            case e: Throwable =>
              failure.compareAndSet(None, Some(s"reader threw ${e.getClass.getName}: ${e.getMessage}")): Unit
          }
      }
      reader.start()

      try {
        var i = 0
        while (i < 100 && failure.get().isEmpty) {
          val staged = (root / s"stage-$i.bin").write(if (i % 2 == 0) bytesB else bytesA)
          staged.atomicMoveTo(target)
          i += 1
        }
      } finally {
        done.set(true)
        reader.join()
      }

      assertEquals(failure.get(), None)
      assert(reads.get() > 0)
    }
  }

}

class PathsTestSuiteNIOTemp extends FunSuite with PathsTestSuite {
  override protected def withRoot[A](f: Path => A): A = {
    val dir = Files.createTempDirectory("paths-tests-")
    try f(dir)
    finally Using(Files.walk(dir)) { stream =>
        stream
          .sorted(java.util.Comparator.reverseOrder)
          .forEachOrdered(Files.deleteIfExists(_))
      }.get
  }
}

class TempSuite extends FunSuite {
  test("temp.file creates an existing regular file; suffix honoured") {
    val p = temp.file("kuro-", ".txt")
    try {
      assert(p.exists())
      assert(p.regularFile())
      assert(p.name.startsWith("kuro-"))
      assert(p.name.endsWith(".txt"))
    } finally p.delete()
  }

  test("temp.dir creates an existing directory") {
    val d = temp.dir("kuro-dir-")
    try {
      assert(d.exists())
      assert(d.dir())
      assert(d.name.startsWith("kuro-dir-"))
    } finally d.delete()
  }

}
