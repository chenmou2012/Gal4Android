package com.gal4mac.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class SaveRulesTest {
    @get:Rule val temp = TemporaryFolder()

    private fun file(path: String) = File(temp.root, path).apply { parentFile.mkdirs(); writeText("x") }
    private fun dir(path: String) = File(temp.root, path).apply { mkdirs() }

    @Test fun kirikiriSavedataInGameDirectory() {
        val game = dir("game")
        file("game/savedata/data0.bmp")
        val ranked = SaveRules.rank(SaveRules.candidates(EngineType.KIRIKIRI, game, "Test", null))
        assertEquals(File(game, "savedata"), ranked.first().directory)
        assertEquals("游戏目录里的存档（savedata）", ranked.first().label)
    }

    @Test fun matchingIgnoresCase() {
        val game = dir("game")
        file("game/SaveData/save.dat")
        val ranked = SaveRules.rank(SaveRules.candidates(EngineType.KIRIKIRI, game, "Test", null))
        assertEquals(File(game, "SaveData"), ranked.single().directory)
    }

    @Test fun unityLocalLowCompanyProduct() {
        val user = dir("users/xuser")
        file("users/xuser/AppData/LocalLow/Company/Product/save.json")
        dir("users/xuser/AppData/LocalLow/Unity/Analytics")
        val ranked = SaveRules.rank(SaveRules.candidates(EngineType.UNITY, dir("game"), "Product", user))
        assertEquals(File(user, "AppData/LocalLow/Company/Product"), ranked.first().directory)
        assertEquals("Wine 里的存档：AppData/LocalLow/Company/Product", ranked.first().label)
        assertTrue(ranked.none { it.directory.path.contains("Unity") })
    }

    @Test fun renpyPrefersGameSavesThenRoaming() {
        val user = dir("users/xuser")
        file("game/game/saves/1-1-LT1.save")
        file("users/xuser/AppData/Roaming/RenPy/MyGame-123/persistent")
        val ranked = SaveRules.rank(SaveRules.candidates(EngineType.RENPY, File(temp.root, "game"), "MyGame", user))
        assertEquals(File(temp.root, "game/game/saves"), ranked[0].directory)
        assertEquals(File(user, "AppData/Roaming/RenPy/MyGame-123"), ranked[1].directory)
        assertEquals(2, ranked.size)
    }

    @Test fun genericFallbacksAndMyGames() {
        val user = dir("users/xuser")
        file("users/xuser/Documents/My Games/Brand/save01.dat")
        val ranked = SaveRules.rank(SaveRules.candidates(EngineType.YURIS, dir("game"), "Test", user))
        assertEquals(File(user, "Documents/My Games/Brand"), ranked.single().directory)
    }

    @Test fun existingFilesComeFirstAndMissingDropped() {
        val game = dir("game")
        dir("game/savedata_zh")
        file("game/savedata/a.sav")
        val ranked = SaveRules.rank(SaveRules.candidates(EngineType.SIGLUS, game, "Test", null))
        assertEquals(listOf(File(game, "savedata"), File(game, "savedata_zh")), ranked.map { it.directory })
        val all = SaveRules.rank(SaveRules.candidates(EngineType.KIRIKIRI, dir("empty"), "Test", null), existingOnly = false)
        assertEquals(File(temp.root, "empty/savedata"), all.single().directory)
    }

    @Test fun symlinkedDocumentsAreIgnored() {
        val user = dir("users/xuser")
        file("sdcard/Download/photo.jpg")
        java.nio.file.Files.createSymbolicLink(File(user, "Documents").toPath(), File(temp.root, "sdcard").toPath())
        val ranked = SaveRules.rank(SaveRules.candidates(EngineType.YURIS, null, "Test", user))
        assertTrue(ranked.isEmpty())
    }

    @Test fun kirikiriCfDatapathPointsIntoWineAppData() {
        val game = temp.newFolder("game")
        val user = temp.newFolder("xuser")
        // "$(appdatapath)/Yuzusoft_HIKARIFIELD/SabbatOfTheWitch" 的 \xNN 写法，与《魔女的夜宴》的 .cf 相同。
        File(game, "SabbatOfTheWitch.cf").writeText(
            "datapath=\"\\x24\\x28\\x61\\x70\\x70\\x64\\x61\\x74\\x61\\x70\\x61\\x74\\x68\\x29/Yuzusoft_HIKARIFIELD/SabbatOfTheWitch\"\n",
        )
        val saves = File(user, "AppData/Roaming/Yuzusoft_HIKARIFIELD/SabbatOfTheWitch").apply { mkdirs() }
        File(saves, "data_0001.bmp").writeText("x")
        val ranked = SaveRules.rank(SaveRules.candidates(EngineType.KIRIKIRI, game, "Sabbat", user))
        assertEquals(saves, ranked.first().directory)
    }

    @Test fun kirikiriUnescapeDecodesUtf8Bytes() {
        assertEquals("$(exepath)/セーブ", SaveRules.unescapeKirikiri("\\x24(exepath)/\\xe3\\x82\\xbb\\xe3\\x83\\xbc\\xe3\\x83\\x96"))
    }
}
