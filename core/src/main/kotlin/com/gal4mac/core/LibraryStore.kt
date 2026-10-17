package com.gal4mac.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

@Serializable
private data class LibraryFile(val version: Int = 1, val games: List<Game> = emptyList())

/** 游戏库，以 JSON 保存在 [storageDirectory]/library.json（与 Gal4Mac 相同的做法）。 */
class LibraryStore(storageDirectory: File) {
    private val file = File(storageDirectory, "library.json")
    private val json = Json { prettyPrint = true; ignoreUnknownKeys = true }

    var games: List<Game> = load()
        private set

    /** 同一位置重复导入时更新检测结果，保留原有记录的 id 和游玩记录。 */
    fun upsert(game: Game): Game {
        val existing = games.firstOrNull { it.location == game.location }
        val merged = existing?.let {
            game.copy(id = it.id, addedAt = it.addedAt, lastPlayed = it.lastPlayed, runnerId = it.runnerId)
        } ?: game
        games = games.filterNot { it.id == merged.id } + merged
        save()
        return merged
    }

    fun update(id: String, transform: (Game) -> Game) {
        games = games.map { if (it.id == id) transform(it) else it }
        save()
    }

    fun remove(id: String) {
        games = games.filterNot { it.id == id }
        save()
    }

    private fun load(): List<Game> =
        if (file.exists()) json.decodeFromString<LibraryFile>(file.readText()).games else emptyList()

    private fun save() {
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, "${file.name}.tmp")
        tmp.writeText(json.encodeToString(LibraryFile.serializer(), LibraryFile(games = games)))
        if (!tmp.renameTo(file)) {
            file.delete()
            tmp.renameTo(file)
        }
    }
}
