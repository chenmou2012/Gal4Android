package com.gal4mac.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.nio.file.Files

class RunnerAndLibraryTest {

    @Test fun wineIsTheDefaultForEveryRecognizedEngine() {
        EngineType.entries.filter { it != EngineType.UNKNOWN }.forEach {
            val first = RunnerResolver.candidates(it).first()
            assertEquals("$it", RunnerKind.WINE, first.kind)
        }
        assertEquals(emptyList<Runner>(), RunnerResolver.candidates(EngineType.UNKNOWN))
    }

    @Test fun nativeInterpretersRemainAsAlternatives() {
        assertEquals(RunnerResolver.KIRIKIROID2, RunnerResolver.candidates(EngineType.KIRIKIRI).last())
        assertEquals(RunnerKind.BUILT_IN_WEBVIEW, RunnerResolver.candidates(EngineType.TYRANO_SCRIPT).last().kind)
    }

    @Test fun userChosenRunnerOverridesRecommendation() {
        val game = Game(name = "Fate", location = "/x", engine = EngineType.KIRIKIRI, runnerId = "winlator")
        assertEquals(RunnerResolver.WINLATOR, game.runner)
        assertNull(Game(name = "?", location = "/y", engine = EngineType.UNKNOWN).runner)
    }

    @Test fun legacyRunnersAreNotInstallableOnAndroid14() {
        val kirikiroid2 = RunnerResolver.KIRIKIROID2.download!!
        assertEquals(true, kirikiroid2.isInstallable(deviceSdk = 31))
        assertEquals(false, kirikiroid2.isInstallable(deviceSdk = 34))
        assertEquals(true, RunnerResolver.WINLATOR.download!!.isInstallable(deviceSdk = 35))
    }

    @Test fun libraryPersistsAndReimportKeepsIdentity() {
        val dir = Files.createTempDirectory("gal4android-lib").toFile()
        try {
            val store = LibraryStore(dir)
            val first = store.upsert(Game(name = "Aokana", location = "content://a", engine = EngineType.UNITY))
            store.update(first.id) { it.copy(lastPlayed = 42, playSeconds = 3600, steamAppId = 1000, name = "苍之彼方") }

            val reimported = LibraryStore(dir).upsert(
                Game(name = "Aokana", location = "content://a", engine = EngineType.UNITY, executable = "Aokana.exe"),
            )
            assertEquals(first.id, reimported.id)
            assertEquals(42L, reimported.lastPlayed)
            assertEquals(3600L, reimported.playSeconds)
            assertEquals(1000, reimported.steamAppId)
            assertEquals("苍之彼方", reimported.name)

            val reloaded = LibraryStore(dir).games
            assertEquals(1, reloaded.size)
            assertEquals("Aokana.exe", reloaded.single().executable)
        } finally {
            dir.deleteRecursively()
        }
    }
}
