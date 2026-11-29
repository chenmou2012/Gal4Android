package com.gal4mac.android

import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/**
 * 打开 Steam 登录页的启动器。登录成功后调用 [onSignedIn]（之后应调用 [SteamSession.refresh] 确认）。
 */
@Composable
fun rememberSteamLoginLauncher(onSignedIn: () -> Unit): () -> Unit {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) onSignedIn()
    }
    return { launcher.launch(SteamLoginActivity.intent(context)) }
}

/** 设置页里的「Steam 账户」分组：登录状态徽章、登录 / 重试 / 退出登录。 */
@Composable
fun SteamAccountSection(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val palette = LocalAppPalette.current
    val scope = rememberCoroutineScope()
    val state by SteamSession.state.collectAsState()
    var confirmSignOut by remember { mutableStateOf(false) }
    val login = rememberSteamLoginLauncher { scope.launch { SteamSession.refresh(context) } }

    LaunchedEffect(state) {
        if (state == SteamLogin.Unknown) SteamSession.refresh(context)
    }

    val statusText = when (val s = state) {
        SteamLogin.Unknown, SteamLogin.Checking -> "正在检查登录状态…"
        is SteamLogin.SignedIn -> if (s.persona != null) "已登录：${s.persona}" else "已连接 Steam"
        SteamLogin.SignedOut -> "未登录。登录后可下载或同步 Steam 云存档"
        SteamLogin.Offline -> "无法连接 Steam，请检查网络"
    }

    ActionGroup(modifier = modifier) {
        ActionRow(
            icon = Icons.Default.AccountCircle,
            iconTint = when (state) {
                is SteamLogin.SignedIn -> palette.success
                SteamLogin.Offline -> palette.warning
                else -> MaterialTheme.colorScheme.secondary
            },
            title = "Steam 账户",
            subtitle = statusText,
            trailing = {
                when (state) {
                    SteamLogin.Unknown, SteamLogin.Checking -> {
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    }
                    is SteamLogin.SignedIn -> {
                        ConsolePill(
                            text = "已连接",
                            containerColor = palette.successContainer,
                            contentColor = palette.success,
                            borderColor = palette.success.copy(alpha = 0.35f),
                        )
                    }
                    SteamLogin.Offline -> {
                        ConsolePill(
                            text = "离线",
                            containerColor = palette.warningContainer,
                            contentColor = palette.warning,
                            borderColor = palette.warning.copy(alpha = 0.35f),
                        )
                    }
                    SteamLogin.SignedOut -> Unit
                }
            },
        )
        HorizontalDivider(color = palette.glassBorder, modifier = Modifier.padding(horizontal = 14.dp))
        when (state) {
            is SteamLogin.SignedIn -> ActionRow(
                icon = Icons.AutoMirrored.Filled.ExitToApp,
                iconTint = palette.danger,
                title = "退出登录",
                titleColor = palette.danger,
                subtitle = "删除保存在本机上的 Steam 登录会话",
                onClick = { confirmSignOut = true },
            )

            SteamLogin.Offline -> {
                ActionRow(
                    icon = Icons.Default.Refresh,
                    iconTint = MaterialTheme.colorScheme.secondary,
                    title = "重新检查状态",
                    onClick = { scope.launch { SteamSession.refresh(context) } },
                )
                HorizontalDivider(color = palette.glassBorder, modifier = Modifier.padding(horizontal = 14.dp))
                ActionRow(
                    icon = Icons.AutoMirrored.Filled.ExitToApp,
                    iconTint = palette.danger,
                    title = "退出登录",
                    titleColor = palette.danger,
                    onClick = { confirmSignOut = true },
                )
            }

            else -> ActionRow(
                icon = Icons.Default.Person,
                iconTint = MaterialTheme.colorScheme.secondary,
                title = "登录 Steam 账户",
                subtitle = "在 Steam 官方网页登录，凭据只保存在这台设备上",
                enabled = state != SteamLogin.Checking,
                onClick = login,
            )
        }
    }

    if (confirmSignOut) {
        ConsoleDialog(
            onDismissRequest = { confirmSignOut = false },
            title = "退出 Steam 登录？",
            icon = Icons.AutoMirrored.Filled.ExitToApp,
            iconTint = palette.danger,
            buttons = {
                TextButton(onClick = { confirmSignOut = false }) { Text("取消") }
                TextButton(onClick = {
                    confirmSignOut = false
                    scope.launch { SteamSession.signOut(context) }
                }) {
                    Text("退出登录", color = palette.danger)
                }
            },
        ) {
            Text(
                text = "退出后，下次读取或下载 Steam 云存档前需要重新登录账户。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
