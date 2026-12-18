package com.radiantbyte.novaclient.router.main

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.radiantbyte.novaclient.game.NeteaseAccountManager
import com.radiantbyte.novaclient.ui.theme.NovaColors
import com.radiantbyte.novaclient.util.LocalSnackbarHostState
import com.radiantbyte.novaclient.util.SnackbarHostStateScope
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NeteasePageContent() {
    SnackbarHostStateScope {
        val context = LocalContext.current
        val snackbarHostState = LocalSnackbarHostState.current

        var cookieInput by remember { mutableStateOf("") }
        var enabled by remember { mutableStateOf(NeteaseAccountManager.enabled) }
        var showConfirm by remember { mutableStateOf(false) }

        val uid = NeteaseAccountManager.uid
        val nickname = NeteaseAccountManager.nickname
        val valid = NeteaseAccountManager.isValid

        val scope = rememberCoroutineScope()

        Scaffold(
            topBar = {
                TopAppBar(
                    title = {
                        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                            Text(
                                "网易账号",
                                style = MaterialTheme.typography.headlineMedium,
                                color = NovaColors.OnSurface
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = NovaColors.Background,
                        titleContentColor = NovaColors.OnSurface
                    )
                )
            },
            bottomBar = {
                SnackbarHost(snackbarHostState, modifier = Modifier.animateContentSize())
            },
            containerColor = NovaColors.Background
        ) { padding ->
            Column(
                Modifier
                    .padding(padding)
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Card(shape = MaterialTheme.shapes.medium) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("登录状态", style = MaterialTheme.typography.titleMedium)
                        Text(
                            when {
                                !valid -> "未登录"
                                enabled -> "已登录（已启用）"
                                else -> "已登录（未启用）"
                            },
                            color = if (valid) NovaColors.Secondary else NovaColors.OnSurfaceVariant
                        )
                        if (valid) {
                            Text("昵称：${nickname ?: "-"}")
                            Text("UID：${uid ?: "-"}")
                        }
                    }
                }

                Card(shape = MaterialTheme.shapes.medium) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("粘贴网易 Cookie / sauth_json", style = MaterialTheme.typography.titleMedium)
                        OutlinedTextField(
                            value = cookieInput,
                            onValueChange = { cookieInput = it },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp),
                            label = { Text("Cookie") },
                            placeholder = { Text("支持 Cookie 头 / JSON / sauth_json 双层") }
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Button(onClick = {
                                val result = NeteaseAccountManager.scan(cookieInput)
                                if (result == null) {
                                    scope.launch {
                                        snackbarHostState.showSnackbar("解析失败：没找到 UID，检查 Cookie 内容")
                                    }
                                } else {
                                    NeteaseAccountManager.save(context, cookieInput, result.first, result.second)
                                    enabled = true
                                    scope.launch {
                                        snackbarHostState.showSnackbar("登录成功：${result.second}（UID ${result.first}）")
                                    }
                                }
                            }) { Text("扫描并保存") }

                            OutlinedButton(onClick = {
                                if (!valid) {
                                    scope.launch { snackbarHostState.showSnackbar("请先登录") }
                                } else {
                                    val next = !enabled
                                    NeteaseAccountManager.setEnabled(context, next)
                                    enabled = next
                                }
                            }) { Text(if (enabled) "停用" else "启用") }
                        }
                    }
                }

                if (valid) {
                    Card(shape = MaterialTheme.shapes.medium) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("启用后", style = MaterialTheme.typography.titleMedium)
                            Text("・辅助登录会改用网易身份（离线链）转发到目标服务器")
                            Text("・服务器页会出现「布吉岛」快捷入口")
                            Text("・点布吉岛卡片自动开辅助并启动 MC")
                        }
                    }
                }

                OutlinedButton(
                    onClick = { showConfirm = true },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("清除网易账号") }
            }
        }

        if (showConfirm) {
            AlertDialog(
                onDismissRequest = { showConfirm = false },
                title = { Text("确认清除") },
                text = { Text("清除后网易 Cookie 与登录状态都会丢掉，需要重新粘贴。") },
                confirmButton = {
                    TextButton(onClick = {
                        NeteaseAccountManager.clear(context)
                        enabled = false
                        cookieInput = ""
                        showConfirm = false
                    }) { Text("清除") }
                },
                dismissButton = {
                    TextButton(onClick = { showConfirm = false }) { Text("取消") }
                }
            )
        }
    }
}
