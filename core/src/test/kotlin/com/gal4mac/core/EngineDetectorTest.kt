package com.gal4mac.core

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

class EngineDetectorTest {
    private lateinit var root: File
    private val detector = EngineDetector()

    @Before fun setUp() { root = Files.createTempDirectory("gal4android").toFile() }
    @After fun tearDown() { root.deleteRecursively() }

    private fun game(name: String, vararg paths: String): FileTree {
        val dir = File(root, name)
        for (path in paths) {
            val file = File(dir, path)
            file.parentFile.mkdirs()
            if (path.endsWith("/")) file.mkdirs() else file.writeText("x")
        }
        dir.mkdirs()
        return LocalFileTree(dir)
    }

    @Test fun unityByDataDirectory() {
        assertEquals(EngineType.UNITY, detector.detect(game("Aokana", "Aokana.exe", "Aokana_Data/")))
    }

    @Test fun unityExecutablePrefersDirectoryName() {
        val dir = game("Aokana", "Aokana.exe", "UnityCrashHandler32.exe", "Aokana_Data/")
        assertEquals("Aokana.exe", detector.findExecutable(dir, EngineType.UNITY))
    }

    @Test fun siglusByExecutable() {
        assertEquals(EngineType.SIGLUS, detector.detect(game("Summer", "SiglusEngine.exe", "Scene.pck")))
    }

    @Test fun clannadIsRealLive() {
        assertEquals(EngineType.REAL_LIVE, detector.detect(game("CLANNAD", "SiglusEngine_Steam.exe")))
    }

    @Test fun kirikiriByXp3IgnoresCase() {
        assertEquals(EngineType.KIRIKIRI, detector.detect(game("Fate", "DATA.XP3", "game.exe")))
    }

    @Test fun tyranoByScenarioFile() {
        assertEquals(EngineType.TYRANO_SCRIPT, detector.detect(game("Tyrano", "index.html", "data/scenario/first.ks")))
    }

    @Test fun renpyByEngineDirectory() {
        assertEquals(EngineType.RENPY, detector.detect(game("DDLC", "renpy/", "game/", "DDLC.exe")))
    }

    @Test fun nscripterByScriptData() {
        assertEquals(EngineType.NSCRIPTER, detector.detect(game("Tsukihime", "nscript.dat", "arc.nsa")))
    }

    @Test fun unknownDirectory() {
        assertEquals(EngineType.UNKNOWN, detector.detect(game("Docs", "readme.txt")))
    }
}
