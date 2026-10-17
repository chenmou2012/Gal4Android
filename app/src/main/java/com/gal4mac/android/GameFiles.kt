package com.gal4mac.android

import android.content.Context
import android.net.Uri
import com.gal4mac.core.FileTree
import com.gal4mac.core.LocalFileTree
import java.io.File

/** 把库里记录的位置（SAF 树 URI 或本地路径）打开为 [FileTree]。 */
object GameFiles {
    fun open(context: Context, location: String): FileTree =
        if (location.startsWith("content://")) {
            DocumentTree.fromTreeUri(context.contentResolver, Uri.parse(location))
        } else {
            LocalFileTree(File(location))
        }
}
