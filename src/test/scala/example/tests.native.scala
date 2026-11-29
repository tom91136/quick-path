//> using target.platform native

package tests

import java.io.IOException
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.Path
import scala.util.Try

import munit.FunSuite
import net.kurobako.paths.*

class CrossDeviceSuite extends FunSuite {

  private val shm = Path.of("/dev/shm")

  private def withTwoDirs[A](f: (Path, Path) => A): A = {
    val a = Files.createTempDirectory(shm, "paths-xdev-a-")
    val b = Files.createTempDirectory("paths-xdev-b-")
    try f(a, b)
    finally {
      val _ = a.delete()
      val _ = b.delete()
    }
  }

  private def crossDevice: Boolean =
    Files.isDirectory(shm) && Files.isWritable(shm) && {
      var result = false
      withTwoDirs { (a, b) =>
        val probe = (a / "probe").writeString("p")
        result = Try(probe.atomicMoveTo(b / "probe")).isFailure
      }
      result
    }

  if (crossDevice) {
    test("atomicMoveTo fails across filesystems without falling back") {
      withTwoDirs { (a, b) =>
        val src = (a / "f.txt").writeString("F")
        intercept[IOException](src.atomicMoveTo(b / "f.txt"))
        assert(src.exists())
        assert(!(b / "f.txt").exists())
      }
    }

    test("writeAtomically fails across filesystems when stagingDir is on another device and cleans up") {
      withTwoDirs { (a, b) =>
        val target = b / "out.txt"
        intercept[IOException] {
          target.writeAtomically(stagingDir = Some(a))(_.writeString("X"))
        }
        assert(!target.exists())
        assertEquals(a.list(recursive = false), Vector.empty)
      }
    }

    test("moveTo moves across filesystems and honours replaceExisting") {
      withTwoDirs { (a, b) =>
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
