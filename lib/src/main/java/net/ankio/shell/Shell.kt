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

package net.ankio.shell

import java.io.Closeable

/**
 * Shell 执行器（优先 root，其次 Shizuku）。
 *
 * 设计目标：
 * - 以最简单直观的方式执行 shell 命令，且不强迫调用方关心使用 root 还是 Shizuku。
 * - 遵循“Never break userspace”：在可用前提下始终维持既有行为（root 优先，失败再走 Shizuku）。
 *
 * 行为说明：
 * - [exec] 将在协程内挂起执行命令；若 root 可用则使用 root，否则若 Shizuku 可用则使用 Shizuku，
 *   两者均不可用则抛出 [IllegalStateException]。
 * - 执行失败（su 不可用、命令超时、Shizuku 服务不可用等）会**抛出异常**，并通过 [logger] 告知，
 *   不再静默返回空串——调用方可据此区分「成功但无输出」与「失败」。
 * - [checkPermission] 仅做可用性探测，不会申请权限。
 * - [close] 会释放 Root 相关资源；Shizuku 由其内部实现自行管理。
 *
 * 使用示例：
 * ```kotlin
 * App.launch {
 *     Shell().use { shell ->
 *         // 建议在 IO 线程调用，避免阻塞主线程
 *         val output = shell.exec("id && getprop ro.build.version.release")
 *         Logger.d("命令输出: $output")
 *     }
 * }
 * ```
 *
 * 注意事项：
 * - root 执行需要 su 环境且已授权。
 * - Shizuku 执行需要 Shizuku 已安装且授予本应用权限。
 * - 该类不主动请求权限，只做能力检测与命令执行。
 * - 如果遇到联发科设备无法正常获取shizuku执行结果的，使用低版本shizuku（3.5.x）重试，https://github.com/RikkaApps/Shizuku/issues/1171
 *
 * @param packageName 应用包名（Shizuku UserService 绑定需要）。
 * @param logger 日志实现，默认 [LogcatShellLogger]；失败时会通过它告知。
 */
class Shell(
    packageName: String,
    private val logger: ShellLogger = LogcatShellLogger(),
) : Closeable {
    private val rootExecutor = RootShell()
    private val shizukuExecutor = ShizukuShell(packageName)
    val TAG = "AnkioShell"

    /**
     * 以 root 身份执行命令。
     * @throws Exception su 不可用、命令超时或执行出错时抛出（并经 [logger] 告知）。
     */
    private suspend fun rootExecCommand(command: String): String {
        logger.debug(TAG, "root => $command")
        return try {
            rootExecutor.execute(command)
        } catch (e: Throwable) {
            logger.error(TAG, "root 执行失败: $command", e)
            throw e
        }
    }

    /**
     * 以 Shizuku 能力执行命令。
     * @throws Exception Shizuku 服务不可用或执行出错时抛出（并经 [logger] 告知）。
     */
    private suspend fun shizukuExecCommand(command: String): String {
        logger.debug(TAG, "shizuku => $command")
        return try {
            shizukuExecutor.runAndGetOutput(command)
        } catch (e: Throwable) {
            logger.error(TAG, "shizuku 执行失败: $command", e)
            throw e
        }
    }

    /**
     * 探测 root 能力是否可用。
     * @return true 表示可使用 root 执行命令。
     */
    fun rootPermission(): Boolean = rootExecutor.openShell()

    /**
     * 探测 Shizuku 能力是否可用（仅检查支持与未被拒绝，不主动拉起授权）。
     * @return true 表示可使用 Shizuku 执行命令。
     */
    fun shizukuPermission(): Boolean =
        shizukuExecutor.isSupported && !shizukuExecutor.isPermissionDenied

    /** 主动拉起 Shizuku 授权（异步，需用户在 Shizuku 中确认）。 */
    fun requestShizukuPermission() {
        shizukuExecutor.requestPermission()
    }

    /** 有任一能力则无需申请；否则拉起 Shizuku 授权。 */
    fun requestPermission() {
        if (!checkPermission()) {
            shizukuExecutor.requestPermission()
        }
    }

    /**
     * 快速检查是否具备任一执行能力（root 或 Shizuku）。
     * @return 至少一种可用返回 true。
     */
    fun checkPermission(): Boolean {
        return rootPermission() || shizukuPermission()
    }

    /**
     * 释放底层资源。
     * - 当前仅需释放 root 相关资源；Shizuku 由其实现自行管理。
     */
    override fun close() {
        rootExecutor.close()
    }

    /**
     * 执行命令（挂起）。
     * 优先尝试 root，其次尝试 Shizuku；若均不可用则抛出异常。
     *
     * 性能与线程：建议在 IO 线程调用；方法本身为挂起函数。
     *
     * @param command 命令（可多行）。
     * @return 命令标准输出文本（已 trim）。
     * @throws IllegalStateException 当 root 与 Shizuku 均不可用时抛出。
     * @throws Exception 命令执行失败（su 不可用、超时等）时抛出，并经 [logger] 告知。
     */
    suspend fun exec(command: String): String {
        if (rootPermission()) return rootExecCommand(command)
        if (shizukuPermission()) return shizukuExecCommand(command)
        val msg = "no any shell permission"
        logger.error(TAG, msg)
        throw IllegalStateException(msg)
    }

    /**
     * 强制以 root 执行（不回落 Shizuku）。
     * @throws IllegalStateException 无 root 权限时抛出。
     */
    suspend fun runAsRoot(command: String): String {
        if (rootPermission()) return rootExecCommand(command)
        val msg = "no root permission"
        logger.error(TAG, msg)
        throw IllegalStateException(msg)
    }

    /**
     * 强制以 Shizuku 执行（不回落 root）。
     * @throws IllegalStateException 无 Shizuku 权限时抛出。
     */
    suspend fun runAsShizuku(command: String): String {
        if (shizukuPermission()) return shizukuExecCommand(command)
        val msg = "no shizuku permission"
        logger.error(TAG, msg)
        throw IllegalStateException(msg)
    }
}
