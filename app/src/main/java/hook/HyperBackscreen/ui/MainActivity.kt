package hook.HyperBackscreen.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import hook.HyperBackscreen.ui.splash.ColdStartSplash

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 新启动的界面播放启动动画；旋转、切换深色模式等重建不再播放
        val playSplash = savedInstanceState == null
        setContent {
            var splashVisible by rememberSaveable { mutableStateOf(playSplash) }
            Box(Modifier.fillMaxSize()) {
                RearScreenApp()
                if (splashVisible) {
                    ColdStartSplash(onFinished = { splashVisible = false })
                }
            }
        }
    }
}
