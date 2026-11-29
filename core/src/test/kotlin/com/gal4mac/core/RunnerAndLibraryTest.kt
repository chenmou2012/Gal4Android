package com.gal4mac.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class RunnerAndLibraryTest {

    @Test fun wineIsTheDefaultForEveryRecognizedEngine() {
        EngineType.entries.filter { it != EngineType.UNKNOWN }.forEach {
            val first = RunnerResolver.candidates(it).first()
            assertEquals("$it", RunnerKind.WINE, first.kind)
        }
        assertEquals(emptyList<Runner>(), RunnerResolver.candidates(EngineType.UNKNOWN))
    }

    @Test fun onlyTyranoKeepsBuiltInWebViewFallback() {
        assertEquals(listOf(RunnerResolver.RUNTIME), RunnerResolver.candidates(EngineType.KIRIKIRI))
        assertEquals(listOf(RunnerResolver.RUNTIME), RunnerResolver.candidates(EngineType.RENPY))
        assertEquals(listOf(RunnerResolver.RUNTIME), RunnerResolver.candidates(EngineType.NSCRIPTER))
        assertEquals(
            listOf(RunnerResolver.RUNTIME, RunnerResolver.TYRANO_WEBVIEW),
            RunnerResolver.candidates(EngineType.TYRANO_SCRIPT),
        )
        assertEquals(listOf(RunnerResolver.RUNTIME, RunnerResolver.TYRANO_WEBVIEW), RunnerResolver.all)
    }

    @Test fun legacyExternalRunnersFallBackToBuiltInWinlator() {
        listOf("kirikiroid2", "winlator", "joiplay", "onscripter").forEach { legacyId ->
            val game = Game(name = "Fate", location = "/x", engine = EngineType.KIRIKIRI, runnerId = legacyId)
            assertEquals("legacy id $legacyId", RunnerResolver.RUNTIME, game.runner)
        }
        val tyranoWeb = Game(name = "Novel", location = "/w", engine = EngineType.TYRANO_SCRIPT, runnerId = "webview")
        assertEquals(RunnerResolver.TYRANO_WEBVIEW, tyranoWeb.runner)
        assertNull(Game(name = "?", location = "/y", engine = EngineType.UNKNOWN).runner)
    }

    @Test fun runnerDownloadRejectsPreAndroid14LegacyTargetSdk() {
        val legacyDownload = RunnerDownload(
            version = "1.0",
            url = "https://example.com/legacy.apk",
            sizeBytes = 1024L,
            sha256 = "0".repeat(64),
            source = "test",
            targetSdk = 11,
        )
        assertEquals(true, legacyDownload.isInstallable(deviceSdk = 31))
        assertEquals(false, legacyDownload.isInstallable(deviceSdk = 34))
        assertEquals(true, legacyDownload.copy(targetSdk = 28).isInstallable(deviceSdk = 35))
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

    @Test fun concurrentUpsertsAndUpdatesPreserveAllGames() {
        val dir = Files.createTempDirectory("gal4android-lib-concurrent").toFile()
        val pool = Executors.newFixedThreadPool(8)
        try {
            val store = LibraryStore(dir)
            val start = CountDownLatch(1)
            val futures = (0 until 8).map { worker ->
                pool.submit {
                    assertTrue(start.await(5, TimeUnit.SECONDS))
                    repeat(10) { item ->
                        val g = store.upsert(Game(name = "G-$worker-$item", location = "/games/$worker/$item", engine = EngineType.KIRIKIRI))
                        store.update(g.id) { it.copy(playSeconds = 123L) }
                    }
                }
            }
            start.countDown()
            futures.forEach { it.get(15, TimeUnit.SECONDS) }

            val reloaded = LibraryStore(dir).games
            assertEquals(80, reloaded.size)
            assertTrue(reloaded.all { it.playSeconds == 123L })
        } finally {
            pool.shutdownNow()
            dir.deleteRecursively()
        }
    }
}
