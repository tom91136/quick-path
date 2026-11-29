//> using target.platform native

package net.kurobako

import java.io.IOException
import java.nio.file.FileStore
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.FileAttributeView
import java.nio.file.attribute.FileStoreAttributeView
import scala.scalanative.unsafe.*
import scala.scalanative.unsigned.*

private[kurobako] final class NativeFileStore(path: Path) extends FileStore {
  private lazy val existing = {
    var candidate = path.toAbsolutePath.normalize()
    while (!Files.exists(candidate) && candidate.getParent != null) candidate = candidate.getParent
    candidate
  }

  override def name(): String        = Option(existing.getRoot).fold(existing.toString)(_.toString)
  override def `type`(): String      = "native"
  override def isReadOnly(): Boolean = !Files.isWritable(existing)

  override def getTotalSpace(): Long       = stats().total
  override def getUsableSpace(): Long      = stats().usable
  override def getUnallocatedSpace(): Long = stats().unallocated
  override def getBlockSize(): Long        = stats().blockSize

  override def supportsFileAttributeView(view: Class[? <: FileAttributeView]): Boolean =
    view != null && {
      val simpleName = view.getSimpleName
      existing.getFileSystem.supportedFileAttributeViews().toArray().exists { supported =>
        simpleName.equalsIgnoreCase(s"${supported}FileAttributeView")
      }
    }

  override def supportsFileAttributeView(name: String): Boolean =
    name != null && existing.getFileSystem.supportedFileAttributeViews().toArray().exists {
      _.asInstanceOf[String].equalsIgnoreCase(name)
    }

  override def getFileStoreAttributeView[V <: FileStoreAttributeView](view: Class[V]): V = null.asInstanceOf[V]

  override def getAttribute(attribute: String): Object = attribute match {
    case "totalSpace"       => java.lang.Long.valueOf(getTotalSpace())
    case "usableSpace"      => java.lang.Long.valueOf(getUsableSpace())
    case "unallocatedSpace" => java.lang.Long.valueOf(getUnallocatedSpace())
    case "blockSize"        => java.lang.Long.valueOf(getBlockSize())
    case other              => throw UnsupportedOperationException(s"Unsupported file store attribute: $other")
  }

  private def stats(): NativeFileStore.Stats = Zone.acquire { implicit zone =>
    val values = stackalloc[CLongLong](4.toUInt)
    if (NativeFileStoreExtern.statvfs(toCString(existing.toString), values) != 0)
      throw IOException(s"Unable to read filesystem statistics for $existing")
    NativeFileStore.Stats(
      blockSize = values(0),
      total = values(1),
      unallocated = values(2),
      usable = values(3)
    )
  }
}

private object NativeFileStore {
  final case class Stats(blockSize: Long, total: Long, unallocated: Long, usable: Long)
}

@extern
private object NativeFileStoreExtern {
  @name("quick_path_statvfs")
  def statvfs(path: CString, values: Ptr[CLongLong]): CInt = extern
}
