package net.ankio.shell.demo

import android.app.Application
import net.ankio.theme.ThemeSettings

class DemoApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // theme 组件要求：Application 初始化后才能读取主题设置
        ThemeSettings.init(this)
    }
}
