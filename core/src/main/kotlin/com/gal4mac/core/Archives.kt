package com.gal4mac.core

import java.net.URI
import java.net.URLDecoder
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

/** 压缩包格式。RAR 只用于识别后提示用户，暂不支持解压。 */
enum class ArchiveFormat { ZIP, SEVEN_ZIP, RAR, UNKNOWN }

/** 分卷的命名方式。 */
enum class VolumeStyle {
    /** game.7z.001、game.zip.001：按字节切开，按顺序拼起来就是完整的压缩包。 */
    NUMBERED,
    /** game.part1.rar。 */
    RAR_PART,
    /** game.r00（老式 RAR 分卷）。 */
    RAR_OLD,
    /** game.z01（ZIP 自带的分卷）。 */
    ZIP_SPLIT,
}

/** 分卷压缩包中的一卷。[index] 从 1 开始（.r00 记为 2，主文件 .rar 记为 1）。 */
data class Volume(val baseName: String, val index: Int, val style: VolumeStyle)

/** 用户选的一组文件能否当作一个压缩包打开。 */
sealed interface VolumeCheck {
    /** 可以打开；[order] 是按卷号排好的输入下标。 */
    data class Ok(val order: List<Int>, val format: ArchiveFormat) : VolumeCheck
    /** 是暂不支持的分卷格式（RAR 分卷、.z01 式 ZIP 分卷）。 */
    data class Unsupported(val style: VolumeStyle) : VolumeCheck
    /** 缺少中间某几卷（卷号从 1 开始）。 */
    data class Missing(val baseName: String, val missing: List<Int>) : VolumeCheck
    /** 选了好几个文件，但它们不是同一个压缩包的分卷。 */
    data object Mixed : VolumeCheck
}

/** 压缩包相关的纯逻辑：识别格式、分卷、安全的解压路径、文件名编码。 */
object Archives {
    private val numbered = Regex("""^(.+)\.(\d{3})$""")
    private val rarPart = Regex("""^(.+)\.part(\d+)\.rar$""", RegexOption.IGNORE_CASE)
    private val rarOld = Regex("""^(.+)\.r(\d{2})$""", RegexOption.IGNORE_CASE)
    private val zipSplit = Regex("""^(.+)\.z(\d{2})$""", RegexOption.IGNORE_CASE)

    /** 按文件头识别；没有文件头或认不出时按扩展名。 */
    fun formatOf(name: String, header: ByteArray? = null): ArchiveFormat {
        if (header != null) {
            fun starts(vararg bytes: Int) = header.size >= bytes.size && bytes.indices.all { header[it] == bytes[it].toByte() }
            when {
                starts(0x50, 0x4B, 0x03, 0x04) || starts(0x50, 0x4B, 0x05, 0x06) || starts(0x50, 0x4B, 0x07, 0x08) ->
                    return ArchiveFormat.ZIP
                starts(0x37, 0x7A, 0xBC, 0xAF, 0x27, 0x1C) -> return ArchiveFormat.SEVEN_ZIP
                starts(0x52, 0x61, 0x72, 0x21, 0x1A, 0x07) -> return ArchiveFormat.RAR
            }
        }
        val lower = name.lowercase()
        val inner = numbered.matchEntire(lower)?.groupValues?.get(1) ?: lower
        return when {
            inner.endsWith(".zip") -> ArchiveFormat.ZIP
            inner.endsWith(".7z") -> ArchiveFormat.SEVEN_ZIP
            inner.endsWith(".rar") || rarOld.matches(inner) -> ArchiveFormat.RAR
            else -> ArchiveFormat.UNKNOWN
        }
    }

    /** 不是分卷时返回 null。 */
    fun volumeOf(name: String): Volume? {
        rarPart.matchEntire(name)?.let { return Volume(it.groupValues[1], it.groupValues[2].toInt(), VolumeStyle.RAR_PART) }
        rarOld.matchEntire(name)?.let { return Volume(it.groupValues[1], it.groupValues[2].toInt() + 2, VolumeStyle.RAR_OLD) }
        zipSplit.matchEntire(name)?.let { return Volume(it.groupValues[1], it.groupValues[2].toInt(), VolumeStyle.ZIP_SPLIT) }
        numbered.matchEntire(name)?.let { return Volume(it.groupValues[1], it.groupValues[2].toInt(), VolumeStyle.NUMBERED) }
        return null
    }

    /** 检查用户选的文件（一个压缩包，或一组 .001/.002… 分卷）。 */
    fun checkVolumes(names: List<String>): VolumeCheck {
        require(names.isNotEmpty())
        val volumes = names.map(::volumeOf)
        if (names.size == 1) {
            val volume = volumes[0] ?: return VolumeCheck.Ok(listOf(0), formatOf(names[0]))
            if (volume.style != VolumeStyle.NUMBERED) return VolumeCheck.Unsupported(volume.style)
            // 只选了一卷：只有总共就一卷时才能打开，但无从得知，按缺少第 2 卷处理。
            return if (volume.index == 1) VolumeCheck.Missing(volume.baseName, listOf(2))
            else VolumeCheck.Missing(volume.baseName, (1 until volume.index).toList())
        }
        volumes.firstOrNull { it != null && it.style != VolumeStyle.NUMBERED }?.let { return VolumeCheck.Unsupported(it.style) }
        if (volumes.any { it == null }) return VolumeCheck.Mixed
        val base = volumes[0]!!.baseName
        if (volumes.any { !it!!.baseName.equals(base, ignoreCase = true) }) return VolumeCheck.Mixed
        val indices = volumes.map { it!!.index }
        if (indices.toSet().size != indices.size) return VolumeCheck.Mixed
        val missing = (1..indices.max()).filter { it !in indices }
        if (missing.isNotEmpty()) return VolumeCheck.Missing(base, missing)
        return VolumeCheck.Ok(indices.withIndex().sortedBy { it.value }.map { it.index }, formatOf(base))
    }

    /** 压缩包文件名去掉扩展名和分卷后缀，作为游戏名的初始值。 */
    fun gameName(fileName: String): String {
        var name = fileName.trim()
        volumeOf(name)?.let { name = it.baseName }
        for (ext in listOf(".zip", ".7z", ".rar")) {
            if (name.endsWith(ext, ignoreCase = true)) name = name.dropLast(ext.length)
        }
        return name.trim().ifEmpty { "新游戏" }
    }

    /**
     * 压缩包里的条目名转换为安全的相对路径；含 ".." 或为空时返回 null，防止解压到目标目录外面。
     * Windows 打包的压缩包可能用反斜杠分隔。
     */
    fun safeEntryPath(entryName: String): String? {
        val parts = entryName.replace('\\', '/').split('/').filter { it.isNotEmpty() && it != "." }
        if (parts.isEmpty() || parts.any { it == ".." || ':' in it || it.any { c -> c.code < 0x20 } }) return null
        return parts.joinToString("/")
    }

    /** 文件夹名里不能有的字符替换掉。 */
    fun safeFolderName(name: String): String =
        name.trim().map { if (it in "/\\:*?\"<>|" || it.code < 0x20) '_' else it }.joinToString("")
            .trim('.', ' ').take(120).ifEmpty { "新游戏" }

    /**
     * 猜测没有 UTF-8 标志的 ZIP 文件名编码。日文游戏多是 Shift_JIS，国内打包的多是 GBK。
     * 全部能按 UTF-8 解码就用 UTF-8；否则 Shift_JIS 解码出假名时选 Shift_JIS，再看能否按 GBK 解码。
     */
    fun guessZipCharset(rawNames: List<ByteArray>): Charset {
        val nonAscii = rawNames.filter { name -> name.any { it < 0 } }
        if (nonAscii.isEmpty() || nonAscii.all { decodes(it, Charsets.UTF_8) }) return Charsets.UTF_8
        val sjis = charsetOrNull("Shift_JIS")
        val gbk = charsetOrNull("GBK")
        if (sjis != null && nonAscii.all { decodes(it, sjis) }) {
            val text = nonAscii.joinToString("") { String(it, sjis) }
            val kana = text.count { it in '぀'..'ヿ' }
            if (kana > 0 || gbk == null || !nonAscii.all { decodes(it, gbk) }) return sjis
        }
        return gbk ?: sjis ?: Charsets.UTF_8
    }

    private fun charsetOrNull(name: String): Charset? = runCatching { Charset.forName(name) }.getOrNull()

    private fun decodes(bytes: ByteArray, charset: Charset): Boolean = try {
        charset.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes))
        true
    } catch (e: CharacterCodingException) {
        false
    }

    /** 只接受 http / https 链接；返回规范化后的链接，不合法时返回 null。 */
    fun normalizeDownloadUrl(text: String): String? {
        val trimmed = text.trim()
        val uri = runCatching { URI(trimmed) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase() ?: return null
        if (scheme != "http" && scheme != "https") return null
        if (uri.host.isNullOrEmpty()) return null
        return trimmed
    }

    /** 下载文件的名字：优先用服务器给的 Content-Disposition，其次是链接最后一段。 */
    fun downloadFileName(url: String, contentDisposition: String?): String {
        contentDisposition?.let { header ->
            Regex("""filename\*\s*=\s*([^']*)'[^']*'([^;]+)""", RegexOption.IGNORE_CASE).find(header)?.let {
                val charset = it.groupValues[1].ifEmpty { "UTF-8" }
                runCatching { URLDecoder.decode(it.groupValues[2].trim().trim('"'), charset) }.getOrNull()
                    ?.let(::cleanFileName)?.let { name -> return name }
            }
            Regex("""filename\s*=\s*"?([^";]+)"?""", RegexOption.IGNORE_CASE).find(header)?.let {
                cleanFileName(it.groupValues[1].trim())?.let { name -> return name }
            }
        }
        val path = runCatching { URI(url).rawPath }.getOrNull().orEmpty()
        val last = path.substringAfterLast('/')
        return runCatching { URLDecoder.decode(last.replace("+", "%2B"), "UTF-8") }.getOrNull()
            ?.let(::cleanFileName) ?: "download"
    }

    private fun cleanFileName(name: String): String? =
        name.substringAfterLast('/').substringAfterLast('\\').trim().takeIf { it.isNotEmpty() && it != "." && it != ".." }
}
