package net.ankio.shell

import java.io.BufferedWriter
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.OutputStreamWriter
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

class RootShell {

    private var process: Process? = null
    private var writer: BufferedWriter? = null

    /**
     * 启动 su shell。
     *
     * 已打开则直接复用（避免每次探测/执行都重新 spawn `su` 进程造成泄漏与开销）。
     *
     * @return true 表示 su shell 可用。
     */
    fun openShell(): Boolean {
        // 复用已存在的 shell，杜绝重复 spawn 导致的进程泄漏
        if (process != null && writer != null) return true
        return try {
            val builder = ProcessBuilder("su").apply {
                redirectErrorStream(true) // stderr 合并进 stdout
            }
            val p = builder.start()
            process = p
            writer = BufferedWriter(OutputStreamWriter(p.outputStream))
            true
        } catch (e: IOException) {
            // su 不可用：返回 false 作为「无 root」信号（非异常路径）
            false
        }
    }

    /**
     * 执行命令并返回标准输出（已 trim；不建议执行交互性命令）。
     *
     * 通过写入命令 + `echo <eofMarker>` 并读取到标记为止来判断命令结束。
     * 标记检测使用滚动尾窗（只检查最后 marker.size 字节），避免旧实现每轮全量
     * `toString()` 造成的 O(n²)。
     *
     * @throws IllegalStateException shell 未打开时抛出。
     * @throws TimeoutException 超过 [timeoutSec] 仍未读到结束标记时抛出。
     */
    fun execute(cmd: String, timeoutSec: Long = 10): String {
        val proc = process ?: throw IllegalStateException("RootShell 未打开，请先调用 openShell()")
        val w = writer ?: throw IllegalStateException("RootShell 未打开，请先调用 openShell()")

        val eofMarker = "--EOF--${System.currentTimeMillis()}"
        w.write("$cmd\n")
        w.write("echo $eofMarker\n")
        w.flush()

        val input = proc.inputStream
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(4096)
        val marker = eofMarker.toByteArray()
        val deadline = System.currentTimeMillis() + TimeUnit.SECONDS.toMillis(timeoutSec)
        // 滚动尾窗：保留上一轮最后 (marker.size - 1) 字节，跨读取边界也能命中标记
        var rolling = ByteArray(0)
        var found = false
        while (System.currentTimeMillis() < deadline && !found) {
            if (input.available() > 0) {
                val len = input.read(buffer)
                if (len > 0) {
                    output.write(buffer, 0, len)
                    val combined = ByteArray(rolling.size + len)
                    System.arraycopy(rolling, 0, combined, 0, rolling.size)
                    System.arraycopy(buffer, 0, combined, rolling.size, len)
                    if (indexOf(combined, marker) >= 0) {
                        found = true
                    } else {
                        val keep = (marker.size - 1).coerceAtMost(combined.size)
                        rolling = combined.copyOfRange(combined.size - keep, combined.size)
                    }
                }
            } else {
                Thread.sleep(50) // 等待数据到达
            }
        }
        if (!found) throw TimeoutException("命令执行超时（${timeoutSec}s）：$cmd")

        // 去除 EOF 标记及其后的部分
        return output.toString().replaceAfter(eofMarker, "").replace(eofMarker, "").trim()
    }

    /**
     * 关闭 shell。无论写入是否成功，最终都销毁进程并释放引用。
     */
    fun close(): Boolean {
        return try {
            writer?.write("exit\n")
            writer?.flush()
            true
        } catch (e: IOException) {
            false
        } finally {
            runCatching { process?.destroy() }
            runCatching { writer?.close() }
            process = null
            writer = null
        }
    }

    /** 在 [data] 中查找 [target] 首次出现的位置；未找到返回 -1。 */
    private fun indexOf(data: ByteArray, target: ByteArray): Int {
        if (target.isEmpty() || data.size < target.size) return -1
        outer@ for (i in 0..data.size - target.size) {
            for (j in target.indices) {
                if (data[i + j] != target[j]) continue@outer
            }
            return i
        }
        return -1
    }
}
