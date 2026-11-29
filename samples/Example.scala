package sample

import java.nio.charset.StandardCharsets
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import scala.collection.immutable.ArraySeq
import scala.util.Using

import net.kurobako.paths.*

object Example {

  private def show(p: Path): Unit =
    println(s"${p.toString}  exists=${p.exists()}  file=${p.regularFile()}  dir=${p.dir()}")

  @main def main(): Unit = {
    val tmp = temp.dir("paths-demo-")
    println(s"root = ${tmp.abs}\n")

    val p = tmp / "notes" / "Example.scala"

    (pwd.abs / "samples" / "Example.scala").copyTo(p)

    println(
      s"name=${p.name} ext=${p.extWithDot(all = true)} ext(all)=${p.extWithDot(all = true)} base=${p.nameWithoutExt(all = true)}"
    )

    p.createParentIfMissing()
      .writeString("hello", StandardCharsets.UTF_8)
      .appendString("\nworld", StandardCharsets.UTF_8)
    println(s"content:\n${p.readString()}")

    val scratch = (tmp / "scratch").createDirIfNotExists()
    val tf      = scratch.newTempFile("tmp-", ".txt").writeString("temp content", StandardCharsets.UTF_8)
    val td      = scratch.newTempDir("work-")
    println(s"temp file=${tf.name}, temp dir=${td.name}")

    val dir = tmp / "notes"
    println(s"list(notes)=${dir.list(ArraySeq, recursive = true).map(_.name)} sizeInBytes(notes)=${dir.sizeInBytes()}")

    val copyDir = tmp / "copy-here" / "notes"
    dir.copyTo(copyDir.createDirIfNotExists())
    show(copyDir / "notes" / p.name)

    val moved = (copyDir / "notes" / p.name).moveTo(tmp / "moved.txt", replaceExisting = true)
    println(s"moved -> ${moved.toString}")

    println(s"sha256(moved)=${moved.sha256()}...")
    moved.truncate(StandardOpenOption.WRITE)
    println(s"after truncate: bytes=${moved.sizeInBytes()}")
    println(s"delete copy tree ok? ${(tmp / "copy-here").delete()}")

    Using((tmp / "archive.zip").openZipFs(create = true)) { fs =>
      (fs :/ "entry.txt").writeString("foo")
    }

    println("\nfinal tree:")
    tmp.list(recursive = true).foreach(show)

    tmp.delete()
  }
}
