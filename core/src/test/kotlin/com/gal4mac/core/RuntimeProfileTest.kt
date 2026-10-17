package com.gal4mac.core

import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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
        assertEquals("wined3d", RuntimeProfile.containerConfig(EngineType.KIRIKIRI)["dxwrapper"]!!.jsonPrimitive.content)
        assertFalse(RuntimeProfile.containerConfig(EngineType.UNITY).containsKey("dxwrapper"))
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
