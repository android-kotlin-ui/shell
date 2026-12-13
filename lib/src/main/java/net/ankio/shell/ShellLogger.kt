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

import android.util.Log

/**
 * Shell 日志接口，由调用方注入；库自带默认实现 [LogcatShellLogger]。
 *
 * 执行失败时库会通过它「告知」调用方，同时抛出异常（双重信号：日志 + 异常）。
 */
interface ShellLogger {
    /** 调试日志。@param tag 通常为 `AnkioShell`。 */
    fun debug(tag: String, message: String)

    /** 错误日志。@param throwable 关联异常，可为 null。 */
    fun error(tag: String, message: String, throwable: Throwable? = null)
}

/** 默认日志实现：输出到 Logcat。 */
class LogcatShellLogger : ShellLogger {
    override fun debug(tag: String, message: String) {
        Log.d(tag, message)
    }

    override fun error(tag: String, message: String, throwable: Throwable?) {
        if (throwable != null) Log.e(tag, message, throwable) else Log.e(tag, message)
    }
}
