package com.gal4mac.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SteamNamesTest {
    @Test fun exeNameSplitsCamelCaseAndDropsCrackSuffix() {
        assertEquals("Sabbat Of The Witch", SteamNames.exeName("SabbatOfTheWitch_crack.exe"))
        assertEquals("Aokana", SteamNames.exeName("Aokana.exe"))
        assertEquals("Riddle Joker", SteamNames.exeName("RiddleJoker_CHS.exe"))
        assertEquals("CLANNAD", SteamNames.exeName("CLANNAD.exe"))
    }

    @Test fun genericExecutablesAreIgnored() {
        assertNull(SteamNames.exeName("Game.exe"))
        assertNull(SteamNames.exeName("UnityCrashHandler32.exe"))
    }

    @Test fun candidatesIncludeFolderAndExeNamesWithoutDuplicates() {
        assertEquals(
            listOf("Sanoba Witch", "Sabbat Of The Witch"),
            SteamNames.queryCandidates("Sanoba Witch", "SabbatOfTheWitch_crack.exe"),
        )
        assertEquals(listOf("Aokana"), SteamNames.queryCandidates("Aokana", "Aokana.exe"))
    }
}
