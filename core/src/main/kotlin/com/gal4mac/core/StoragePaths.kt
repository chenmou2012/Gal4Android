package com.gal4mac.core

import java.net.URLDecoder

/**
 * 把 SAF 树 URI 换算成真实文件路径。
 *
 * Winlator 只接受 Unix 路径（再按容器的盘符映射换算成 D:\、E:\），
 * 而游戏目录是用户通过系统文件选择器授权的 content:// URI。
 * 只支持内部存储（ExternalStorageProvider 的 primary 卷），SD 卡等其他卷返回 null。
 */
object StoragePaths {
    private const val EXTERNAL_STORAGE_TREE = "content://com.android.externalstorage.documents/tree/"
    const val PRIMARY_STORAGE = "/storage/emulated/0"

    fun toFilePath(location: String): String? {
        if (location.startsWith("/")) return location
        if (!location.startsWith(EXTERNAL_STORAGE_TREE)) return null
        val documentId = URLDecoder.decode(location.removePrefix(EXTERNAL_STORAGE_TREE).substringBefore('/'), "UTF-8")
        val volume = documentId.substringBefore(':')
        val relative = documentId.substringAfter(':', "")
        if (volume != "primary") return null
        return if (relative.isEmpty()) PRIMARY_STORAGE else "$PRIMARY_STORAGE/$relative"
    }
}
