//> using target.platform jvm
//> using test.dep com.google.jimfs:jimfs:1.3.2

package tests

import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.Path

import com.google.common.jimfs.Configuration
import com.google.common.jimfs.Jimfs
import munit.FunSuite
import net.kurobako.paths.*

class PathsTestSuiteJimFS extends FunSuite with PathsTestSuite {
  override protected def withRoot[A](f: Path => A): A = {
    val fs = Jimfs.newFileSystem(Configuration.unix())
    try {
      val root = fs.getPath("/sandbox").createDirIfNotExists()
      f(root)
    } finally fs.close()
  }
}

class CrossDeviceSuite extends FunSuite {

  private val shm = Path.of("/dev/shm")

  private def withTwoDevices[A](f: (Path, Path) => A): A = {
    val a = Files.createTempDirectory(shm, "paths-xdev-a-")
    val b = Files.createTempDirectory("paths-xdev-b-")
    try f(a, b)
    finally {
      val _ = a.delete()
      val _ = b.delete()
    }
  }

  private val available =
    Files.isDirectory(shm) && Files.isWritable(shm) &&
      Files.getFileStore(shm) != Files.getFileStore(Path.of(System.getProperty("java.io.tmpdir")))

  if (available) {
    test("atomicMoveTo fails across filesystems without falling back") {
      withTwoDevices { (a, b) =>
        val src = (a / "f.txt").writeString("F")
        intercept[AtomicMoveNotSupportedException](src.atomicMoveTo(b / "f.txt"))
        assert(src.exists())
        assert(!(b / "f.txt").exists())

        val dir = (a / "d").createDirIfNotExists()
        val _   = (dir / "x").writeString("x")
        intercept[AtomicMoveNotSupportedException](dir.atomicMoveTo(b / "d"))
        assert((dir / "x").exists())
      }
    }

    test("writeAtomically fails across filesystems when stagingDir is on another device and cleans up") {
      withTwoDevices { (a, b) =>
        val target = b / "out.txt"
        intercept[AtomicMoveNotSupportedException] {
          target.writeAtomically(stagingDir = Some(a))(_.writeString("X"))
        }
        assert(!target.exists())
        assertEquals(a.list(recursive = false), Vector.empty)
      }
    }

    test("moveTo moves across filesystems and honours replaceExisting") {
      withTwoDevices { (a, b) =>
        val src = (a / "f.txt").writeString("NEW")
        val dst = (b / "f.txt").writeString("OLD")

        intercept[FileAlreadyExistsException](src.moveTo(dst))
        assertEquals(dst.readString(), "OLD")
        assertEquals(src.readString(), "NEW")

        assertEquals(src.moveTo(dst, replaceExisting = true), dst)
        assertEquals(dst.readString(), "NEW")
        assert(!src.exists())
      }
    }
  }
}
