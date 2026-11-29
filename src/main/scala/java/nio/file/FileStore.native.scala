//> using target.platform native

package java.nio.file

import java.io.IOException
import java.nio.file.attribute.FileAttributeView
import java.nio.file.attribute.FileStoreAttributeView

/** Scala Native's JDK subset declares `FileStore` to the compiler but does not yet ship its runtime definition. */
abstract class FileStore protected () {
  def name(): String
  def `type`(): String
  def isReadOnly(): Boolean
  @throws[IOException]
  def getTotalSpace(): Long
  @throws[IOException]
  def getUsableSpace(): Long
  @throws[IOException]
  def getUnallocatedSpace(): Long
  @throws[IOException]
  def getBlockSize(): Long = 1L
  def supportsFileAttributeView(view: Class[? <: FileAttributeView]): Boolean
  def supportsFileAttributeView(name: String): Boolean
  def getFileStoreAttributeView[V <: FileStoreAttributeView](view: Class[V]): V
  @throws[IOException]
  def getAttribute(attribute: String): Object
}
