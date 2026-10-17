package com.gal4mac.core

import java.io.File
import java.io.InputStream

/**
 * 只读目录抽象。
 *
 * Android 上游戏目录通常来自 SAF（content:// 树），没有真实路径；
 * 检测逻辑只依赖这个接口，JVM 测试用 [LocalFileTree]，App 用 DocumentFile 实现。
 */
interface FileTree {
    val name: String
    val isDirectory: Boolean
    val size: Long
    fun children(): List<FileTree>
    fun openStream(): InputStream?
}

/** 按名字查找子项（Android 文件系统区分大小写，而 Windows 游戏的文件名大小写很随意）。 */
fun FileTree.child(name: String): FileTree? =
    children().firstOrNull { it.name.equals(name, ignoreCase = true) }

/** 按 "a/b/c" 形式的相对路径逐级查找。 */
fun FileTree.resolve(path: String): FileTree? =
    path.split('/').filter { it.isNotEmpty() }.fold(this as FileTree?) { node, part -> node?.child(part) }

class LocalFileTree(private val file: File) : FileTree {
    override val name: String get() = file.name
    override val isDirectory: Boolean get() = file.isDirectory
    override val size: Long get() = file.length()
    override fun children(): List<FileTree> = file.listFiles()?.map(::LocalFileTree) ?: emptyList()
    override fun openStream(): InputStream? = if (file.isFile) file.inputStream() else null
}
