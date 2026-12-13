package net.ankio.shell

import org.junit.Assert.*
import org.junit.Test

/** Shell.kt 的权限探测逻辑测试（不依赖实际 root/Shizuku 环境）。
 *
 * 注意：rootExecutor.openShell() 和 shizukuExecutor 的方法在
 * 无 root / 无 Shizuku 的机器上会返回 false，因此这些测试
 * 验证的是 "返回类型正确" 而非 "返回特定布尔值"。
 */
class ShellPermissionTest {

    @Test fun checkPermissionReturnsBoolean() {
        val shell = Shell("test.package")
        // 在无 root 无 Shizuku 的机器上应为 false；在有 root 的模拟器上可能为 true
        val result = shell.checkPermission()
        assertNotNull("checkPermission 不应返回 null", result)
        shell.close()
    }

    @Test fun rootPermissionReturnsBoolean() {
        val shell = Shell("test.package")
        val result = shell.rootPermission()
        assertNotNull("rootPermission 不应返回 null", result)
        shell.close()
    }

    @Test fun checkPermissionDoesNotThrow() {
        val shell = Shell("test.package")
        shell.checkPermission()
        shell.close()
    }

    @Test fun closeIsSafeMultipleTimes() {
        val shell = Shell("test.package")
        shell.close()
        // 多次 close 不应抛异常
        shell.close()
    }
}
