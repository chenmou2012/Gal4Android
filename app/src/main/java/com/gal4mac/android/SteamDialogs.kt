package com.gal4mac.android

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gal4mac.core.Game
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 给普通用户看的网络错误说明。 */
private fun steamErrorText(error: Throwable): String = when (error) {
    is SteamNotSignedInException -> "Steam 登录已失效，请重新登录。"
    is SteamPageChangedException -> "Steam 页面有变化，暂时无法读取云存档。"
    is java.net.SocketTimeoutException, is java.net.UnknownHostException, is java.net.ConnectException ->
        "连不上 Steam。国内网络访问 Steam 可能不稳定，请稍后重试，或打开网络加速后再试"
    is IOException -> "无法连接 Steam，请检查网络后重试"
    else -> "Steam 暂时没有响应，请稍后再试"
}

// ---------------------------------------------------------------------------------------------
// 匹配 Steam 游戏
// ---------------------------------------------------------------------------------------------

/** 匹配 Steam 游戏：关联后使用 Steam 的封面，并可以下载云存档。 */
@Composable
fun SteamMatchDialog(game: Game, viewModel: LibraryViewModel, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val games by viewModel.games.collectAsState()
    val current = games.firstOrNull { it.id == game.id } ?: game

    var query by remember { mutableStateOf(game.name) }
    var results by remember { mutableStateOf<List<SteamSearchResult>>(emptyList()) }
    var selected by remember { mutableStateOf<SteamSearchResult?>(null) }
    var searching by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var searchToken by remember { mutableIntStateOf(0) }
    var applying by remember { mutableStateOf(false) }
    var searchJob by remember { mutableStateOf<Job?>(null) }

    val linkedName by produceState<String?>(null, current.steamAppId) {
        value = current.steamAppId?.let { id -> runCatching { SteamMetadata.details(id)?.name }.getOrNull() }
    }

    fun search(autoSelect: Boolean = false) {
        val term = query.trim()
        if (term.isEmpty()) {
            message = "请输入游戏名称"
            return
        }
        searchJob?.cancel()
        val token = ++searchToken
        searching = true
        message = null
        selected = null
        searchJob = scope.launch {
            try {
                val found = SteamMetadata.search(term)
                if (token != searchToken) return@launch
                results = found
                if (autoSelect) selected = found.firstOrNull()?.takeIf { it.score >= 0.9 }
                if (found.isEmpty()) message = "没有找到这个游戏，换个名字试试（例如日文或英文原名）"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (token == searchToken) message = steamErrorText(e)
            } finally {
                if (token == searchToken) searching = false
            }
        }
    }

    fun apply(result: SteamSearchResult) {
        applying = true
        scope.launch {
            viewModel.updateGame(current) { it.copy(steamAppId = result.appId) }
            val posterUpdated = withContext(Dispatchers.IO) {
                val file = File(context.cacheDir, "steam-poster-${result.appId}.jpg")
                try {
                    SteamMetadata.downloadPoster(result.appId, file) && Covers.importFile(context, current, file)
                } catch (_: Exception) {
                    false
                } finally {
                    file.delete()
                }
            }
            viewModel.showMessage(
                if (posterUpdated) "已关联《${result.name}》，封面已更新" else "已关联《${result.name}》（暂时没能下载封面）",
            )
            applying = false
            onDismiss()
        }
    }

    LaunchedEffect(Unit) { search(autoSelect = true) }

    AlertDialog(
        onDismissRequest = { if (!applying) onDismiss() },
        icon = { Icon(Icons.Default.Search, contentDescription = null) },
        title = { Text("匹配 Steam 游戏") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    "找到《${current.name}》对应的 Steam 游戏，就能用上 Steam 的封面，还能下载云存档。",
                    style = MaterialTheme.typography.bodyMedium,
                )
                current.steamAppId?.let { appId ->
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            Modifier.padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                "已关联：" + (linkedName?.let { "《$it》" } ?: "Steam 游戏 $appId"),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(enabled = !applying, onClick = {
                                viewModel.updateGame(current) { it.copy(steamAppId = null) }
                                // 用户手动取消的，不要再被自动匹配关联回去。
                                SteamAutoMatch.markTried(context, current, tried = true)
                                viewModel.showMessage("已取消关联 Steam 游戏")
                            }) { Text("取消关联") }
                        }
                    }
                }
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it.replace('\n', ' ') },
                    label = { Text("游戏名称") },
                    singleLine = true,
                    enabled = !applying,
                    trailingIcon = {
                        IconButton(onClick = { search() }, enabled = !applying) {
                            Icon(Icons.Default.Search, contentDescription = "搜索")
                        }
                    },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { search() }),
                    modifier = Modifier.fillMaxWidth(),
                )
                when {
                    applying -> BusyRow("正在关联并下载封面…")
                    searching -> BusyRow("正在搜索 Steam…")
                    message != null -> Text(
                        message!!,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                if (!searching && results.isNotEmpty()) {
                    LazyColumn(
                        Modifier.heightIn(max = 300.dp).fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        items(results, key = { it.appId }) { result ->
                            SearchResultRow(
                                result = result,
                                selected = selected?.appId == result.appId,
                                linked = current.steamAppId == result.appId,
                                enabled = !applying,
                                onClick = { selected = result },
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { selected?.let(::apply) },
                enabled = selected != null && !applying && !searching,
            ) { Text("关联") }
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !applying) { Text("取消") } },
    )
}

@Composable
private fun SearchResultRow(
    result: SteamSearchResult,
    selected: Boolean,
    linked: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val thumbnail by produceState<Bitmap?>(null, result.thumbnailUrl) {
        value = result.thumbnailUrl?.let { SteamMetadata.loadImage(it, maxWidth = 240) }
    }
    Row(
        Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.small)
            .background(if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerHighest)
            .selectable(selected = selected, enabled = enabled, role = Role.RadioButton, onClick = onClick)
            .padding(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            Modifier
                .size(width = 96.dp, height = 36.dp)
                .clip(MaterialTheme.shapes.extraSmall)
                .background(MaterialTheme.colorScheme.surfaceVariant),
        ) {
            thumbnail?.let {
                Image(it.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.size(96.dp, 36.dp))
            }
        }
        Column(Modifier.weight(1f)) {
            Text(
                result.name,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (linked) {
                Text("当前关联", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
            }
        }
        RadioButton(selected = selected, onClick = null, enabled = enabled)
    }
}

@Composable
private fun BusyRow(text: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}

// ---------------------------------------------------------------------------------------------
// Steam 云存档
// ---------------------------------------------------------------------------------------------

private sealed interface CloudStep {
    data object CheckingLogin : CloudStep
    data object NeedLogin : CloudStep
    data object Listing : CloudStep
    data class Ready(val files: List<SteamCloudFile>, val locations: List<SaveLocation>) : CloudStep
    data class Downloading(val done: Int, val total: Int) : CloudStep
    data object Importing : CloudStep
    data class Finished(val summary: String, val warning: String?) : CloudStep
    data class Failed(val message: String, val needLogin: Boolean = false) : CloudStep
}

/** 从 Steam 云端下载存档，导入到游戏的存档目录。 */
@Composable
fun SteamCloudDialog(game: Game, viewModel: LibraryViewModel, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val appId = game.steamAppId
    var step by remember { mutableStateOf<CloudStep>(CloudStep.CheckingLogin) }
    var target by remember { mutableStateOf<SaveLocation?>(null) }
    var job by remember { mutableStateOf<Job?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    val login = rememberSteamLoginLauncher { reload++ }

    DisposableEffect(Unit) {
        onDispose {
            job?.cancel()
            if (appId != null) SteamSession.clearCache(context, appId)
        }
    }

    if (appId == null) {
        AlertDialog(
            onDismissRequest = onDismiss,
            icon = { Icon(AppIcons.CloudDownload, contentDescription = null) },
            title = { Text("Steam 云存档") },
            text = { Text("这个游戏还没有关联 Steam 游戏。请先在游戏菜单里选「匹配 Steam 游戏」。") },
            confirmButton = { TextButton(onClick = onDismiss) { Text("好") } },
        )
        return
    }

    // 打开时以及登录回来后：检查登录 → 读取云端文件列表和本地存档位置。
    LaunchedEffect(reload) {
        step = CloudStep.CheckingLogin
        when (SteamSession.refresh(context)) {
            SteamLogin.Offline -> { step = CloudStep.Failed("无法连接 Steam，请检查网络"); return@LaunchedEffect }
            !is SteamLogin.SignedIn -> { step = CloudStep.NeedLogin; return@LaunchedEffect }
            else -> {}
        }
        step = CloudStep.Listing
        step = try {
            coroutineScope {
                // 还没有存档目录时（没玩过或没存过档），用按引擎推测的默认位置，导入时会自动创建。
                val locations = async(Dispatchers.IO) {
                    runCatching { Saves.locate(context, game).ifEmpty { listOfNotNull(Saves.defaultTarget(context, game)) } }
                        .getOrDefault(emptyList())
                }
                val files = SteamSession.cloudFiles(appId)
                val found = locations.await()
                if (target == null || target !in found) target = found.firstOrNull()
                CloudStep.Ready(files, found)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: SteamNotSignedInException) {
            CloudStep.NeedLogin
        } catch (e: Exception) {
            CloudStep.Failed(steamErrorText(e))
        }
    }

    fun startDownload(files: List<SteamCloudFile>, location: SaveLocation) {
        job = scope.launch {
            try {
                // 云端不同目录里可能有同名文件，导入到同一个目录时只保留第一个。
                val unique = files.distinctBy { it.name.lowercase() }
                val skipped = files.size - unique.size
                val downloaded = SteamSession.download(context, appId, unique) { done, total ->
                    step = CloudStep.Downloading(done, total)
                }
                if (downloaded.files.isEmpty()) {
                    step = CloudStep.Failed("没能下载任何存档文件，请稍后再试")
                    return@launch
                }
                step = CloudStep.Importing
                val result = withContext(Dispatchers.IO) {
                    Saves.importFiles(context, game, downloaded.files, location.directory)
                }
                val warnings = buildList {
                    if (downloaded.failed.isNotEmpty()) add("${downloaded.failed.size} 个文件下载失败：" + downloaded.failed.take(5).joinToString("、"))
                    if (skipped > 0) add("云端有 $skipped 个同名文件，已跳过")
                }
                step = CloudStep.Finished(
                    summary = buildString {
                        append("已导入 ${result.imported} 个存档文件到「${location.label}」。")
                        result.backupDirectory?.let { append("\n原来的同名存档已备份到：${it.path}") }
                    },
                    warning = warnings.joinToString("\n").ifEmpty { null },
                )
                viewModel.showMessage("已从 Steam 导入 ${result.imported} 个存档文件")
            } catch (e: CancellationException) {
                throw e
            } catch (e: SteamNotSignedInException) {
                step = CloudStep.NeedLogin
            } catch (e: IOException) {
                step = CloudStep.Failed(steamErrorText(e))
            } catch (e: Exception) {
                step = CloudStep.Failed("导入存档时出错：${e.message ?: "未知错误"}")
            } finally {
                SteamSession.clearCache(context, appId)
            }
        }
    }

    val busy = step is CloudStep.Downloading || step is CloudStep.Importing
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        icon = { Icon(AppIcons.CloudDownload, contentDescription = null) },
        title = { Text("Steam 云存档") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                when (val s = step) {
                    CloudStep.CheckingLogin -> BusyRow("正在检查 Steam 登录…")
                    CloudStep.Listing -> BusyRow("正在读取云存档列表…")
                    CloudStep.NeedLogin -> {
                        Text("需要先登录 Steam 账户，才能下载《${game.name}》的云存档。")
                        Hint("登录在 Steam 官方网页上进行，登录信息只保存在这台设备上。也可以在「设置」里登录。")
                    }
                    is CloudStep.Failed -> Text(s.message, color = MaterialTheme.colorScheme.error)
                    is CloudStep.Ready -> CloudReady(s, target, onTarget = { target = it })
                    is CloudStep.Downloading -> {
                        Text("正在下载 ${s.done} / ${s.total}", style = MaterialTheme.typography.titleSmall)
                        LinearProgressIndicator(
                            progress = { if (s.total > 0) s.done.toFloat() / s.total else 0f },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    CloudStep.Importing -> BusyRow("正在导入存档…")
                    is CloudStep.Finished -> {
                        Text(s.summary)
                        s.warning?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                    }
                }
            }
        },
        confirmButton = {
            when (val s = step) {
                CloudStep.NeedLogin -> TextButton(onClick = login) { Text("去登录") }
                is CloudStep.Failed -> TextButton(onClick = { reload++ }) { Text("重试") }
                is CloudStep.Ready -> {
                    val location = target
                    TextButton(
                        onClick = { if (location != null) startDownload(s.files, location) },
                        enabled = s.files.isNotEmpty() && location != null,
                    ) { Text("下载并导入") }
                }
                is CloudStep.Finished -> TextButton(onClick = onDismiss) { Text("完成") }
                else -> {}
            }
        },
        dismissButton = {
            if (step !is CloudStep.Finished) {
                TextButton(onClick = {
                    job?.cancel()
                    onDismiss()
                }) { Text("取消") }
            }
        },
    )
}

@Composable
private fun CloudReady(step: CloudStep.Ready, target: SaveLocation?, onTarget: (SaveLocation) -> Unit) {
    if (step.files.isEmpty()) {
        Text("Steam 云端没有这个游戏的存档。")
        Hint("如果你在电脑上玩过，请确认 Steam 云同步已开启，并且用的是同一个 Steam 账户。")
        return
    }
    Text("云端有 ${step.files.size} 个存档文件", style = MaterialTheme.typography.titleSmall)
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth(),
    ) {
        LazyColumn(Modifier.heightIn(max = 150.dp).padding(vertical = 6.dp)) {
            items(step.files) { file ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
                    Text(
                        file.path,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.MiddleEllipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (file.sizeText.isNotEmpty()) {
                        Text(
                            file.sizeText,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = 8.dp),
                        )
                    }
                }
            }
        }
    }
    if (step.locations.isEmpty()) {
        Text("没有找到这个游戏的存档位置，先运行一次游戏再试", color = MaterialTheme.colorScheme.error)
        return
    }
    Text("导入到", style = MaterialTheme.typography.titleSmall)
    Column {
        step.locations.forEach { location ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(MaterialTheme.shapes.small)
                    .selectable(selected = location == target, role = Role.RadioButton, onClick = { onTarget(location) })
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = location == target, onClick = null, modifier = Modifier.padding(horizontal = 8.dp))
                Column(Modifier.weight(1f)) {
                    Text(location.label, style = MaterialTheme.typography.bodyMedium)
                    Text(
                        location.directory.path,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.MiddleEllipsis,
                    )
                }
            }
        }
    }
    Hint("同名的本地存档会先备份，不会丢失。")
}

@Composable
private fun Hint(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}
