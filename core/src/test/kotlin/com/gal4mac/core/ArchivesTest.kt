package com.gal4mac.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.nio.charset.Charset

class ArchivesTest {
    @Test fun formatFromHeaderWinsOverExtension() {
        val sevenZip = byteArrayOf(0x37, 0x7A, 0xBC.toByte(), 0xAF.toByte(), 0x27, 0x1C, 0, 4)
        assertEquals(ArchiveFormat.SEVEN_ZIP, Archives.formatOf("download", sevenZip))
        assertEquals(ArchiveFormat.ZIP, Archives.formatOf("game.7z", byteArrayOf(0x50, 0x4B, 3, 4)))
        assertEquals(ArchiveFormat.RAR, Archives.formatOf("game.bin", "Rar!\u001A\u0007\u0001".toByteArray()))
    }

    @Test fun formatFromExtension() {
        assertEquals(ArchiveFormat.ZIP, Archives.formatOf("Game.ZIP"))
        assertEquals(ArchiveFormat.SEVEN_ZIP, Archives.formatOf("game.7z.001"))
        assertEquals(ArchiveFormat.RAR, Archives.formatOf("game.part1.rar"))
        assertEquals(ArchiveFormat.UNKNOWN, Archives.formatOf("readme.txt"))
    }

    @Test fun recognisesVolumes() {
        assertEquals(Volume("game.7z", 2, VolumeStyle.NUMBERED), Archives.volumeOf("game.7z.002"))
        assertEquals(Volume("game", 1, VolumeStyle.RAR_PART), Archives.volumeOf("game.part01.rar"))
        assertEquals(VolumeStyle.ZIP_SPLIT, Archives.volumeOf("game.z01")?.style)
        assertEquals(VolumeStyle.RAR_OLD, Archives.volumeOf("game.r00")?.style)
        assertNull(Archives.volumeOf("game.zip"))
    }

    @Test fun singleArchiveIsOk() {
        assertEquals(VolumeCheck.Ok(listOf(0), ArchiveFormat.ZIP), Archives.checkVolumes(listOf("game.zip")))
    }

    @Test fun numberedVolumesAreSorted() {
        assertEquals(
            VolumeCheck.Ok(listOf(2, 0, 1), ArchiveFormat.SEVEN_ZIP),
            Archives.checkVolumes(listOf("game.7z.002", "game.7z.003", "game.7z.001")),
        )
    }

    @Test fun reportsMissingAndUnsupportedVolumes() {
        assertEquals(VolumeCheck.Missing("game.7z", listOf(2)), Archives.checkVolumes(listOf("game.7z.001")))
        assertEquals(VolumeCheck.Missing("game.7z", listOf(2)), Archives.checkVolumes(listOf("game.7z.001", "game.7z.003")))
        assertEquals(VolumeCheck.Unsupported(VolumeStyle.RAR_PART), Archives.checkVolumes(listOf("game.part1.rar")))
        assertEquals(VolumeCheck.Mixed, Archives.checkVolumes(listOf("a.7z.001", "b.7z.002")))
        assertEquals(VolumeCheck.Mixed, Archives.checkVolumes(listOf("a.zip", "b.zip")))
    }

    @Test fun gameNameStripsExtensions() {
        assertEquals("サノバウィッチ", Archives.gameName("サノバウィッチ.zip"))
        assertEquals("Aokana", Archives.gameName("Aokana.7z.001"))
        assertEquals("Summer Pockets", Archives.gameName("Summer Pockets.part1.rar"))
    }

    @Test fun entryPathsCannotEscape() {
        assertEquals("Game/data.xp3", Archives.safeEntryPath("Game\\data.xp3"))
        assertEquals("Game/data.xp3", Archives.safeEntryPath("/Game/./data.xp3"))
        assertNull(Archives.safeEntryPath("../evil.sh"))
        assertNull(Archives.safeEntryPath("Game/../../evil"))
        assertNull(Archives.safeEntryPath("C:/Windows/evil"))
        assertNull(Archives.safeEntryPath("/"))
    }

    @Test fun guessesShiftJisAndGbk() {
        val sjis = Charset.forName("Shift_JIS")
        val gbk = Charset.forName("GBK")
        assertEquals(Charsets.UTF_8, Archives.guessZipCharset(listOf("游戏/开始.exe".toByteArray(Charsets.UTF_8), "a.txt".toByteArray())))
        assertEquals(sjis, Archives.guessZipCharset(listOf("サノバウィッチ/起動.exe".toByteArray(sjis))))
        assertEquals(gbk, Archives.guessZipCharset(listOf("星之终途/启动游戏.exe".toByteArray(gbk))))
    }

    @Test fun downloadUrlsAndNames() {
        assertEquals("https://example.com/a.zip", Archives.normalizeDownloadUrl("  https://example.com/a.zip "))
        assertNull(Archives.normalizeDownloadUrl("ftp://example.com/a.zip"))
        assertNull(Archives.normalizeDownloadUrl("example.com/a.zip"))
        assertEquals("游戏 1.7z", Archives.downloadFileName("https://x.com/d/%E6%B8%B8%E6%88%8F%201.7z?k=1", null))
        assertEquals("real.zip", Archives.downloadFileName("https://x.com/get", "attachment; filename=\"real.zip\""))
        assertEquals("中文.zip", Archives.downloadFileName("https://x.com/get", "attachment; filename*=UTF-8''%E4%B8%AD%E6%96%87.zip"))
        assertEquals("download", Archives.downloadFileName("https://x.com/", null))
    }
}
