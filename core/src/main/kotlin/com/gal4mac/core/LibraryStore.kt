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
    private val lock = Any()

    private var _games: List<Game> = load()
    val games: List<Game>
        get() = synchronized(lock) { _games }

    /** 同一位置重复导入时只更新检测结果（引擎、主程序），保留用户数据：名字、游玩记录、各项设置。 */
    fun upsert(game: Game): Game = synchronized(lock) {
        val existing = _games.firstOrNull { it.location == game.location }
        val merged = existing?.copy(engine = game.engine, executable = game.executable) ?: game
        _games = _games.filterNot { it.id == merged.id } + merged
        saveLocked(_games)
        merged
    }

    fun update(id: String, transform: (Game) -> Game) = synchronized(lock) {
        _games = _games.map { if (it.id == id) transform(it) else it }
        saveLocked(_games)
    }

    fun remove(id: String) = synchronized(lock) {
        _games = _games.filterNot { it.id == id }
        saveLocked(_games)
    }

    private fun load(): List<Game> =
        if (file.exists()) json.decodeFromString<LibraryFile>(file.readText()).games else emptyList()

    private fun saveLocked(snapshot: List<Game>) {
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, "${file.name}.tmp")
        tmp.writeText(json.encodeToString(LibraryFile.serializer(), LibraryFile(games = snapshot)))
        if (!tmp.renameTo(file)) {
            file.delete()
            if (!tmp.renameTo(file)) {
                tmp.copyTo(file, overwrite = true)
                tmp.delete()
            }
        }
    }
}
