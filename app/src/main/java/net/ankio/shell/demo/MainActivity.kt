package net.ankio.shell.demo

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.ankio.shell.Shell
import net.ankio.shell.ShellLogger
import net.ankio.shell.ShizukuShell
import net.ankio.theme.AnkioTheme
import net.ankio.theme.BaseComposeActivity
import net.ankio.theme.compat.ThemeCard
import net.ankio.theme.compat.ThemePrimaryButton
import net.ankio.theme.compat.ThemeSecondaryButton
import net.ankio.theme.compat.ThemeText
import net.ankio.theme.compat.ThemeTextField

/** Shell 库 demo：演示全部公开 API（含 exec / runAsRoot / runAsShizuku / runCommand / 权限探测与申请），
 *  以及「失败抛异常 + 注入 logger 告知」的新行为。使用 theme 组件，与 ai/theme demo 风格一致。 */
class MainActivity : BaseComposeActivity() {
    @Composable
    override fun Content() {
        ShellDemoScreen()
    }
}

@Composable
fun ShellDemoScreen() {
    val context = LocalContext.current
    val d = AnkioTheme.design
    val scope = rememberCoroutineScope()

    var command by rememberSaveable { mutableStateOf("id") }
    var output by remember { mutableStateOf<String?>(null) }
    var outputError by remember { mutableStateOf(false) }
    var permText by remember { mutableStateOf("…") }
    val logLines = remember { mutableStateListOf<String>() }

    // 自定义 logger：演示「外部传入 log 实现告知」——失败时库经它输出，同时抛异常
    val logger = remember {
        object : ShellLogger {
            override fun debug(tag: String, message: String) {
                logLines.add(0, "D/$tag: $message")
            }

            override fun error(tag: String, message: String, throwable: Throwable?) {
                val t = throwable?.let { " ← ${it.javaClass.simpleName}: ${it.message}" } ?: ""
                logLines.add(0, "E/$tag: $message$t")
            }
        }
    }
    val shell = remember { Shell(context.packageName, logger) }
    // ShizukuShell 单独演示：runCommand（fire-and-forget）与 isReady 也是公开 API
    val shizukuShell = remember { ShizukuShell(context.packageName) }

    fun refreshPerm() {
        scope.launch {
            val text = withContext(Dispatchers.IO) {
                "checkPermission=${shell.checkPermission()}  root=${shell.rootPermission()}" +
                    "  shizuku=${shell.shizukuPermission()}  shizukuReady=${shizukuShell.isReady}"
            }
            permText = text
        }
    }

    LaunchedEffect(Unit) { refreshPerm() }
    DisposableEffect(Unit) { onDispose { shell.close() } }

    // 执行命令：阻塞调用放 IO，结果/异常回主线程更新状态；失败会捕获并展示异常（库已抛异常）
    fun runCmd(block: suspend () -> String) {
        scope.launch {
            output = null
            val outcome = withContext(Dispatchers.IO) {
                try {
                    Result.success(block())
                } catch (e: Throwable) {
                    Result.failure(e)
                }
            }
            outcome.onSuccess { o ->
                output = o.ifBlank { "（命令成功，无输出）" }
                outputError = false
            }.onFailure { e ->
                output = "${e.javaClass.simpleName}: ${e.message}"
                outputError = true
            }
            refreshPerm()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // 权限状态 + 申请
        ThemeCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ThemeText("权限状态", d.type.rowTitle, d.colors.text)
                ThemeText(permText, d.type.body, d.colors.muted)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ThemeSecondaryButton(onClick = { refreshPerm() }, text = "刷新", modifier = Modifier.weight(1f))
                    ThemeSecondaryButton(onClick = { shell.requestPermission() }, text = "requestPermission", modifier = Modifier.weight(1f))
                    ThemeSecondaryButton(onClick = { shell.requestShizukuPermission() }, text = "requestShizuku", modifier = Modifier.weight(1f))
                }
            }
        }

        // 命令输入
        ThemeTextField(
            value = command,
            onValueChange = { command = it },
            modifier = Modifier.fillMaxWidth(),
            label = "命令",
            placeholder = "id",
        )

        // 执行入口
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ThemePrimaryButton(onClick = { runCmd { shell.exec(command) } }, text = "exec", modifier = Modifier.weight(1f))
            ThemeSecondaryButton(onClick = { runCmd { shell.runAsRoot(command) } }, text = "runAsRoot", modifier = Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ThemeSecondaryButton(onClick = { runCmd { shell.runAsShizuku(command) } }, text = "runAsShizuku", modifier = Modifier.weight(1f))
            ThemeSecondaryButton(onClick = {
                scope.launch {
                    withContext(Dispatchers.IO) { shizukuShell.runCommand(command) }
                    output = "（runCommand 为 fire-and-forget，结果见下方日志）"
                    outputError = false
                    refreshPerm()
                }
            }, text = "runCommand", modifier = Modifier.weight(1f))
        }

        // 输出 / 异常
        ThemeCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                ThemeText("输出", d.type.rowTitle, d.colors.text)
                ThemeText(
                    output ?: "（尚未执行）",
                    d.type.body,
                    if (outputError) d.colors.danger else d.colors.text,
                )
            }
        }

        // logger 告知
        ThemeCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                ThemeText("日志（ShellLogger 告知）", d.type.rowTitle, d.colors.text)
                if (logLines.isEmpty()) {
                    ThemeText("（暂无日志）", d.type.body, d.colors.muted)
                } else {
                    logLines.take(20).forEach { line ->
                        ThemeText(line, d.type.caption, d.colors.muted)
                    }
                }
            }
        }
    }
}
