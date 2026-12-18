package org.panboost

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import dagger.hilt.android.AndroidEntryPoint
import android.graphics.Color as AndroidColor
import org.panboost.ui.PanBoostApp
import org.panboost.ui.theme.PanBoostTheme

/**
 * 唯一 Activity（第 1 周骨架）。
 *
 * 单 Activity + Compose 导航的现代形态（对标 YunX/NowInAndroid）：
 * 首屏即空 Compose 页面；第 3-4 周的 feature 屏幕全部经
 * NavHost 挂进来，不再出现多个 Activity 的生命周期/返回栈竞争
 * （Kivy 时代 v3.2.0/v3.2.1 双 Activity 黑屏的结构性根源）。
 */
@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // v0.35：edge-to-edge——内容延伸到状态栏/导航栏，配合各页 AppTopBar
        // 的 windowInsetsPadding 精确消费一次，消除标题上方的大块重复留白。
        // v0.37：状态栏图标改深色——浅色背景 + 透明状态栏下默认浅色图标看不清
        //（截图里时间/电量"被盖"即此）。深色图标 + 透明底，字清晰且不占额外高度。
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT),
        )
        setContent {
            PanBoostTheme {
                PanBoostApp()
            }
        }
    }
}
