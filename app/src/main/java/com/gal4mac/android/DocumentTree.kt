package com.gal4mac.android

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import com.gal4mac.core.FileTree
import java.io.InputStream

/**
 * 基于 SAF 的 [FileTree]。
 *
 * 直接查询 DocumentsContract，一次拿到子项的名字、类型和大小；
 * DocumentFile 每读一个属性都要单独跨进程查询，大目录会很慢。
 */
class DocumentTree private constructor(
    private val resolver: ContentResolver,
    private val treeUri: Uri,
    private val documentId: String,
    override val name: String,
    override val isDirectory: Boolean,
    override val size: Long,
) : FileTree {

    private val cachedChildren: List<FileTree> by lazy { queryChildren() }

    val uri: Uri get() = DocumentsContract.buildDocumentUriUsingTree(treeUri, documentId)

    override fun children(): List<FileTree> = if (isDirectory) cachedChildren else emptyList()

    override fun openStream(): InputStream? =
        if (isDirectory) null else resolver.openInputStream(uri)

    private fun queryChildren(): List<FileTree> {
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, documentId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
        )
        val result = mutableListOf<FileTree>()
        resolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
            while (cursor.moveToNext()) {
                result += DocumentTree(
                    resolver = resolver,
                    treeUri = treeUri,
                    documentId = cursor.getString(0),
                    name = cursor.getString(1) ?: "",
                    isDirectory = cursor.getString(2) == DocumentsContract.Document.MIME_TYPE_DIR,
                    size = if (cursor.isNull(3)) 0 else cursor.getLong(3),
                )
            }
        }
        return result
    }

    companion object {
        /** 从 ACTION_OPEN_DOCUMENT_TREE 返回的树 URI 创建根节点。 */
        fun fromTreeUri(resolver: ContentResolver, treeUri: Uri): DocumentTree {
            val rootId = DocumentsContract.getTreeDocumentId(treeUri)
            val rootUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, rootId)
            val name = resolver.query(
                rootUri, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null,
            )?.use { if (it.moveToFirst()) it.getString(0) else null }
                ?: rootId.substringAfterLast('/').substringAfterLast(':')
            return DocumentTree(resolver, treeUri, rootId, name, isDirectory = true, size = 0)
        }
    }
}
