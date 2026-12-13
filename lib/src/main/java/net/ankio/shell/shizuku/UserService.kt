/*
 * Copyright (C) 2025 ankio(ankio@ankio.net)
 * Licensed under the Apache License, Version 3.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *         http://www.apache.org/licenses/LICENSE-3.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package net.ankio.shell.shizuku

import androidx.annotation.Keep
import net.ankio.shell.IUserService
import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.system.exitProcess


class UserService @Keep constructor() : IUserService.Stub() {

    override fun destroy() {
        exitProcess(0)
    }

    override fun execCommand(command: String?): String {
        if (command.isNullOrBlank()) return ""

        // 用 ProcessBuilder，通过 sh -c 来解析复合命令，并合并 stderr 到 stdout
        val process = try {
            ProcessBuilder("sh", "-c", command)
                .redirectErrorStream(true)
                .start()
        } catch (e: Exception) {
            throw RuntimeException("命令启动失败: $command", e)
        }

        val output = StringBuilder()
        // 边读边等，不要先 waitFor 再读；放子线程读以便施加超时
        val reader = thread(isDaemon = true) {
            try {
                BufferedReader(InputStreamReader(process.inputStream)).use { r ->
                    var line: String?
                    while (r.readLine().also { line = it } != null) {
                        output.appendLine(line)
                    }
                }
            } catch (e: Exception) {
                // 超时会 destroy 进程导致流关闭，这里忽略
            }
        }

        reader.join(TimeUnit.SECONDS.toMillis(EXEC_TIMEOUT_SEC))
        if (reader.isAlive) {
            process.destroy()
            throw RuntimeException("命令执行超时（${EXEC_TIMEOUT_SEC}s）: $command")
        }
        return output.toString()
    }

    companion object {
        /** Shizuku 服务端命令执行超时（秒）。AIDL 不便传参，故用常量；Shizuku IPC 开销留了些余量。 */
        private const val EXEC_TIMEOUT_SEC = 30L
    }
}
