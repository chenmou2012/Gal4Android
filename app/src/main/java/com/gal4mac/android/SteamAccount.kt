package com.gal4mac.android

import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/**
 * 打开 Steam 登录页的启动器。登录成功后调用 [onSignedIn]（之后应调用 [SteamSession.refresh] 确认）。
 * 用法：`val login = rememberSteamLoginLauncher { ... }; login()`。
 */
@Composable
fun rememberSteamLoginLauncher(onSignedIn: () -> Unit): () -> Unit {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) onSignedIn()
    }
    return { launcher.launch(SteamLoginActivity.intent(context)) }
}

/** 设置页里的「Steam 账户」分组：登录状态、登录 / 退出登录。 */
@Composable
fun SteamAccountSection(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by SteamSession.state.collectAsState()
    var confirmSignOut by remember { mutableStateOf(false) }
    val login = rememberSteamLoginLauncher { scope.launch { SteamSession.refresh(context) } }

    LaunchedEffect(state) {
        if (state == SteamLogin.Unknown) SteamSession.refresh(context)
    }

    val itemColors = ListItemDefaults.colors(containerColor = Color.Transparent)
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = modifier.fillMaxWidth(),
    ) {
        Column {
            ListItem(
                colors = itemColors,
                leadingContent = { Icon(Icons.Default.AccountCircle, contentDescription = null) },
                headlineContent = { Text("Steam 账户") },
                supportingContent = {
                    Text(
                        when (val s = state) {
                            SteamLogin.Unknown, SteamLogin.Checking -> "正在检查登录状态…"
                            is SteamLogin.SignedIn -> if (s.persona != null) "已登录：${s.persona}" else "已登录"
                            SteamLogin.SignedOut -> "未登录。登录后可以把 Steam 云存档下载到这台设备。"
                            SteamLogin.Offline -> "无法连接 Steam，请检查网络"
                        },
                    )
                },
                trailingContent = if (state == SteamLogin.Checking || state == SteamLogin.Unknown) {
                    { CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp) }
                } else {
                    null
                },
            )
            HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
            when (state) {
                is SteamLogin.SignedIn -> ListItem(
                    colors = itemColors,
                    leadingContent = { Icon(Icons.AutoMirrored.Filled.ExitToApp, contentDescription = null) },
                    headlineContent = { Text("退出登录") },
                    supportingContent = { Text("删除保存在这台设备上的 Steam 登录信息") },
                    modifier = Modifier.clickable { confirmSignOut = true },
                )
                SteamLogin.Offline -> {
                    ListItem(
                        colors = itemColors,
                        leadingContent = { Icon(Icons.Default.Refresh, contentDescription = null) },
                        headlineContent = { Text("重试") },
                        modifier = Modifier.clickable { scope.launch { SteamSession.refresh(context) } },
                    )
                    ListItem(
                        colors = itemColors,
                        leadingContent = { Icon(Icons.AutoMirrored.Filled.ExitToApp, contentDescription = null) },
                        headlineContent = { Text("退出登录") },
                        modifier = Modifier.clickable { confirmSignOut = true },
                    )
                }
                else -> ListItem(
                    colors = itemColors,
                    leadingContent = { Icon(Icons.Default.Person, contentDescription = null) },
                    headlineContent = { Text("登录 Steam") },
                    supportingContent = { Text("在 Steam 官方网页上登录，登录信息只保存在这台设备上") },
                    modifier = Modifier.clickable(enabled = state != SteamLogin.Checking) { login() },
                )
            }
        }
    }

    if (confirmSignOut) {
        AlertDialog(
            onDismissRequest = { confirmSignOut = false },
            title = { Text("退出 Steam 登录？") },
            text = { Text("退出后，下载云存档前需要重新登录。") },
            confirmButton = {
                TextButton(onClick = {
                    confirmSignOut = false
                    scope.launch { SteamSession.signOut(context) }
                }) { Text("退出登录") }
            },
            dismissButton = { TextButton(onClick = { confirmSignOut = false }) { Text("取消") } },
        )
    }
}
