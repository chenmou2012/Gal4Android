package com.gal4mac.android

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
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
        "连不上 Steam。国内网络访问可能不稳定，请稍后重试或开启加速后再试"
    is IOException -> "无法连接 Steam，请检查网络后重试"
    else -> "Steam 暂时没有响应，请稍后再试"
}

// ---------------------------------------------------------------------------------------------
// 匹配 Steam 游戏
// ---------------------------------------------------------------------------------------------

/** 匹配 Steam 游戏：关联后自动更新封面与作品详情，并可下载云存档。 */
@Composable
fun SteamMatchDialog(game: Game, viewModel: LibraryViewModel, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val palette = LocalAppPalette.current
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
                if (found.isEmpty()) message = "没有找到相关作品，可换日文或英文原名试试"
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
                if (posterUpdated) "已关联《${result.name}》，封面已更新" else "已关联《${result.name}》（封面下载失败）",
            )
            applying = false
            onDismiss()
        }
    }

    LaunchedEffect(Unit) { search(autoSelect = true) }

    ConsoleDialog(
        onDismissRequest = { if (!applying) onDismiss() },
        dismissible = !applying,
        title = "匹配 Steam 作品",
        subtitle = current.name,
        icon = AppIcons.Language,
        iconTint = MaterialTheme.colorScheme.secondary,
        buttons = {
            TextButton(onClick = onDismiss, enabled = !applying) { Text("取消") }
            Spacer(Modifier.width(6.dp))
            Button(
                onClick = { selected?.let(::apply) },
                enabled = selected != null && !applying && !searching,
                shape = RoundedCornerShape(12.dp),
            ) {
                Text("确认关联")
            }
        },
    ) {
        current.steamAppId?.let { appId ->
            Surface(
                color = MaterialTheme.colorScheme.secondary.copy(alpha = 0.14f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.35f)),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(start = 12.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "当前：" + (linkedName?.let { "《$it》" } ?: "App #$appId"),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.secondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        enabled = !applying,
                        onClick = {
                            viewModel.updateGame(current) { it.copy(steamAppId = null) }
                            SteamAutoMatch.markTried(context, current, tried = true)
                            viewModel.showMessage("已取消关联 Steam 游戏")
                        },
                    ) {
                        Text("解绑")
                    }
                }
            }
        }

        OutlinedTextField(
            value = query,
            onValueChange = { query = it.replace('\n', ' ') },
            label = { Text("搜索作品名称") },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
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
            applying -> BusyIndicatorRow("正在关联并下载高清封面…")
            searching -> BusyIndicatorRow("正在搜索 Steam 商店…")
            message != null -> Text(
                text = message.orEmpty(),
                style = MaterialTheme.typography.bodySmall,
                color = palette.danger,
            )
        }

        if (!searching && results.isNotEmpty()) {
            LazyColumn(
                modifier = Modifier
                    .heightIn(max = 260.dp)
                    .fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(6.dp),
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
}

@Composable
private fun SearchResultRow(
    result: SteamSearchResult,
    selected: Boolean,
    linked: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val palette = LocalAppPalette.current
    val thumbnail by produceState<Bitmap?>(null, result.thumbnailUrl) {
        value = result.thumbnailUrl?.let { SteamMetadata.loadImage(it, maxWidth = 240) }
    }
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (selected) {
            MaterialTheme.colorScheme.secondary.copy(alpha = 0.16f)
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = BorderStroke(
            width = 1.dp,
            color = if (selected) MaterialTheme.colorScheme.secondary.copy(alpha = 0.55f) else palette.glassBorder,
        ),
        modifier = Modifier
            .fillMaxWidth()
            .selectable(selected = selected, enabled = enabled, role = Role.RadioButton, onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(width = 88.dp, height = 34.dp)
                    .clip(RoundedCornerShape(7.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest),
            ) {
                thumbnail?.let {
                    Image(
                        bitmap = it.asImageBitmap(),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.size(88.dp, 34.dp),
                    )
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = result.name,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (linked) {
                    Text(
                        text = "当前关联",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.secondary,
                    )
                }
            }
            RadioButton(selected = selected, onClick = null, enabled = enabled)
        }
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
    data class Failed(val message: String) : CloudStep
}

/** 从 Steam 云端下载存档，导入到游戏的存档目录。 */
@Composable
fun SteamCloudDialog(game: Game, viewModel: LibraryViewModel, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val palette = LocalAppPalette.current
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
        ConsoleDialog(
            onDismissRequest = onDismiss,
            title = "Steam 云存档",
            icon = AppIcons.CloudDownload,
            iconTint = MaterialTheme.colorScheme.secondary,
            buttons = {
                Button(onClick = onDismiss, shape = RoundedCornerShape(12.dp)) { Text("知道了") }
            },
        ) {
            Text(
                text = "此游戏尚未关联 Steam 作品。请先使用「Steam 作品关联」绑定对应条目。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        return
    }

    LaunchedEffect(reload) {
        step = CloudStep.CheckingLogin
        when (SteamSession.refresh(context)) {
            SteamLogin.Offline -> {
                step = CloudStep.Failed("无法连接 Steam，请检查网络")
                return@LaunchedEffect
            }
            !is SteamLogin.SignedIn -> {
                step = CloudStep.NeedLogin
                return@LaunchedEffect
            }
            else -> {}
        }
        step = CloudStep.Listing
        step = try {
            coroutineScope {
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
                    if (skipped > 0) add("云端存在 $skipped 个重名文件，已自动跳过")
                }
                step = CloudStep.Finished(
                    summary = buildString {
                        append("已导入 ${result.imported} 个存档文件至「${location.label}」。")
                        result.backupDirectory?.let { append("\n同名旧存档已自动备份至：${it.path}") }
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
    ConsoleDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        dismissible = !busy,
        title = "Steam 云存档",
        subtitle = game.name,
        icon = AppIcons.CloudDownload,
        iconTint = MaterialTheme.colorScheme.secondary,
        buttons = {
            if (step !is CloudStep.Finished) {
                TextButton(onClick = {
                    job?.cancel()
                    onDismiss()
                }) { Text("取消") }
                Spacer(Modifier.width(6.dp))
            }
            when (val s = step) {
                CloudStep.NeedLogin -> Button(onClick = login, shape = RoundedCornerShape(12.dp)) { Text("前往登录") }
                is CloudStep.Failed -> Button(onClick = { reload++ }, shape = RoundedCornerShape(12.dp)) { Text("重试") }
                is CloudStep.Ready -> {
                    val location = target
                    Button(
                        onClick = { if (location != null) startDownload(s.files, location) },
                        enabled = s.files.isNotEmpty() && location != null,
                        shape = RoundedCornerShape(12.dp),
                    ) { Text("下载并导入") }
                }

                is CloudStep.Finished -> Button(onClick = onDismiss, shape = RoundedCornerShape(12.dp)) { Text("完成") }
                else -> {}
            }
        },
    ) {
        when (val s = step) {
            CloudStep.CheckingLogin -> BusyIndicatorRow("正在验证 Steam 会话…")
            CloudStep.Listing -> BusyIndicatorRow("正在读取云存档列表…")
            CloudStep.NeedLogin -> {
                Text("需要先登录 Steam 账户，才能拉取《${game.name}》的云端存档。", style = MaterialTheme.typography.bodyMedium)
                ConsoleHint("登录在 Steam 官方页面完成，Cookie 仅保留在这台设备中。")
            }

            is CloudStep.Failed -> ConsoleHint(s.message, isWarning = true)
            is CloudStep.Ready -> CloudReady(s, target, onTarget = { target = it })
            is CloudStep.Downloading -> {
                Text("正在下载 ${s.done} / ${s.total}", style = MaterialTheme.typography.titleSmall)
                LinearProgressIndicator(
                    progress = { if (s.total > 0) s.done.toFloat() / s.total else 0f },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .clip(CircleShape),
                )
            }

            CloudStep.Importing -> BusyIndicatorRow("正在写入本地存档目录…")
            is CloudStep.Finished -> {
                Text(s.summary, style = MaterialTheme.typography.bodyMedium)
                s.warning?.let { ConsoleHint(it, isWarning = true) }
            }
        }
    }
}

@Composable
private fun CloudReady(step: CloudStep.Ready, target: SaveLocation?, onTarget: (SaveLocation) -> Unit) {
    val palette = LocalAppPalette.current
    if (step.files.isEmpty()) {
        Text("Steam 云端没有这款游戏的存档文件。", style = MaterialTheme.typography.bodyMedium)
        ConsoleHint("如曾在电脑上游玩过，请确认电脑端 Steam 云同步已完成上传。")
        return
    }

    Text("云端共有 ${step.files.size} 个存档文件", style = MaterialTheme.typography.titleSmall)
    ConsolePanel(shape = RoundedCornerShape(14.dp)) {
        LazyColumn(
            modifier = Modifier
                .heightIn(max = 150.dp)
                .padding(vertical = 8.dp),
        ) {
            items(step.files) { file ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = file.path,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.MiddleEllipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (file.sizeText.isNotEmpty()) {
                        Text(
                            text = file.sizeText,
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
        ConsoleHint("还没有找到可写入的存档路径，请先运行一次游戏后再试。", isWarning = true)
        return
    }

    Text("导入目标位置", style = MaterialTheme.typography.titleSmall)
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        step.locations.forEach { location ->
            val selected = location == target
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = if (selected) MaterialTheme.colorScheme.secondary.copy(alpha = 0.14f) else MaterialTheme.colorScheme.surfaceContainerLow,
                contentColor = MaterialTheme.colorScheme.onSurface,
                border = BorderStroke(
                    1.dp,
                    if (selected) MaterialTheme.colorScheme.secondary.copy(alpha = 0.45f) else palette.glassBorder,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .selectable(selected = selected, role = Role.RadioButton, onClick = { onTarget(location) }),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = selected, onClick = null)
                    Column(modifier = Modifier.weight(1f)) {
                        Text(location.label, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                        Text(
                            text = location.directory.path,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.MiddleEllipsis,
                        )
                    }
                }
            }
        }
    }
    ConsoleHint("同名的本地现有存档会在导入前先自动备份。")
}
