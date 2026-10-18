package com.gal4mac.core

import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RuntimeProfileTest {
    private val game = Game(
        id = "0123456789abcdef",
        name = "Sanoba Witch",
        location = "content://com.android.externalstorage.documents/tree/primary%3ADownload%2FGames%2FSanoba%20Witch",
        engine = EngineType.KIRIKIRI,
        executable = "SabbatOfTheWitch.exe",
    )

    @Test fun twoDimensionalEnginesUseWineD3D() {
        assertEquals("dxvk", RuntimeProfile.containerConfig(EngineType.KIRIKIRI)["dxwrapper"]!!.jsonPrimitive.content)
        assertEquals("dxvk", RuntimeProfile.containerConfig(EngineType.UNITY)["dxwrapper"]!!.jsonPrimitive.content)
    }

    @Test fun localeAddsLanguageVariables() {
        val automatic = RuntimeProfile.containerConfig(game)["envVars"]!!.jsonPrimitive.content
        assertFalse("LC_ALL" in automatic)
        val japanese = RuntimeProfile.containerConfig(game.copy(locale = WineLocale.JAPANESE))["envVars"]!!.jsonPrimitive.content
        assertTrue(japanese.endsWith(" LC_ALL=ja_JP.UTF-8 LANG=ja_JP.UTF-8"))
        assertTrue(RuntimeProfile.containerConfigJson(game.copy(locale = WineLocale.SIMPLIFIED_CHINESE)).contains("LC_ALL=zh_CN.UTF-8"))
        assertEquals(RuntimeProfile.containerConfigJson(EngineType.KIRIKIRI), RuntimeProfile.containerConfigJson(game))
    }

    @Test fun containerNameIsUniquePerGame() {
        assertEquals("Gal4Android Sanoba Witch [01234567]", RuntimeProfile.containerName(game))
    }

    @Test fun execPathJoinsRealDirectoryAndExecutable() {
        assertEquals("/storage/emulated/0/Download/Games/Sanoba Witch/SabbatOfTheWitch.exe", RuntimeProfile.execPath(game))
        assertNull(RuntimeProfile.execPath(game.copy(executable = null)))
    }

    @Test fun runtimeIsTheDefaultWineRunner() {
        assertEquals(RunnerResolver.RUNTIME, RunnerResolver.candidates(EngineType.KIRIKIRI).first())
    }
}
