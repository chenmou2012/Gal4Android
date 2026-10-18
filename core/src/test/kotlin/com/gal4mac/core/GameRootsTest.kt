package com.gal4mac.core

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

class GameRootsTest {
    private lateinit var root: File

    @Before fun setUp() { root = Files.createTempDirectory("gameroots").toFile() }
    @After fun tearDown() { root.deleteRecursively() }

    private fun files(vararg paths: String): FileTree {
        for (path in paths) {
            val file = File(root, path)
            file.parentFile.mkdirs()
            if (path.endsWith("/")) file.mkdirs() else file.writeText("x")
        }
        return LocalFileTree(root)
    }

    @Test fun rootItself() {
        assertEquals(emptyList<String>(), GameRoots.find(files("game.exe", "data.xp3")))
    }

    @Test fun wrappedTwice() {
        assertEquals(listOf("Sanoba", "Sanoba"), GameRoots.find(files("Sanoba/Sanoba/SabbatOfTheWitch.exe", "Sanoba/readme.txt")))
    }

    @Test fun skipsRedistAndMacMetadata() {
        val tree = files("__MACOSX/Game/x.exe", "CommonRedist/vcredist.exe", "ZGame/Game.exe", "ZGame/Game_Data/")
        assertEquals(listOf("ZGame"), GameRoots.find(tree))
    }

    @Test fun installerAloneIsNotAGame() {
        assertNull(GameRoots.find(files("setup.exe", "readme.txt")))
    }

    @Test fun respectsDepthLimit() {
        assertNull(GameRoots.find(files("a/b/c/d/game.exe"), maxDepth = 3))
        assertEquals(listOf("a", "b", "c", "d"), GameRoots.find(files("a/b/c/d/game.exe"), maxDepth = 4))
    }
}
