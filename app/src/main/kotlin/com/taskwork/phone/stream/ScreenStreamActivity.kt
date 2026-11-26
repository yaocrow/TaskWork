package com.taskwork.phone.stream

import android.media.projection.MediaProjectionConfig
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.taskwork.TaskWorkApplication
import com.taskwork.core.ui.components.GradientButton
import com.taskwork.core.ui.components.PillBadge
import com.taskwork.core.ui.components.SakuraCard
import com.taskwork.core.ui.theme.CoralRed
import com.taskwork.core.ui.theme.CreamBackground
import com.taskwork.core.ui.theme.InkPrimary
import com.taskwork.core.ui.theme.InkSecondary
import com.taskwork.core.ui.theme.MintGreen
import com.taskwork.core.ui.theme.SoftOutline
import com.taskwork.core.ui.theme.TaskWorkTheme
import com.taskwork.core.ui.theme.ThemeMode

/**
 * P2.0 control surface.
 *
 * The live frame is deliberately not rendered in this activity: MediaProjection
 * captures the whole screen, so an in-phone preview would film itself and create
 * an infinite mirror. The frame is exposed on 127.0.0.1:8765 and viewed from the
 * host browser through `adb forward`. P2.1 will feed the same JPEG frames to the
 * AI observation loop.
 */
class ScreenStreamActivity : ComponentActivity() {

    private val projectionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val data = result.data
        if (result.resultCode == RESULT_OK && data != null) {
            ScreenStreamService.start(this, result.resultCode, data)
        } else {
            ScreenStreamBus.fail("没有获得屏幕共享授权")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as TaskWorkApplication
        setContent {
            val themeMode by app.container.preferences.themeMode
                .collectAsStateWithLifecycle(initialValue = ThemeMode.SYSTEM)
            TaskWorkTheme(themeMode = themeMode) {
                ScreenStreamScreen(
                    onBack = { finish() },
                    onStart = ::requestScreenShare,
                    onStop = {
                        ScreenStreamService.stop(this)
                        ScreenStreamBus.markRunning(false)
                        ScreenStreamBus.clearError()
                    }
                )
            }
        }
    }

    private fun requestScreenShare() {
        val manager = getSystemService(MediaProjectionManager::class.java)
        if (manager == null) {
            ScreenStreamBus.fail("当前设备不支持 MediaProjection")
            return
        }
        runCatching {
            val captureIntent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                manager.createScreenCaptureIntent(
                    MediaProjectionConfig.createConfigForDefaultDisplay()
                )
            } else {
                manager.createScreenCaptureIntent()
            }
            projectionLauncher.launch(captureIntent)
        }.onFailure {
            ScreenStreamBus.fail("无法打开屏幕共享授权：${it.message ?: "未知错误"}")
        }
    }

    override fun onDestroy() {
        // Leaving the preview page must not stop capture: the foreground service is the
        // long-lived part that feeds AI observations. Only the explicit stop button or
        // the notification action ends it.
        super.onDestroy()
    }
}

@Composable
private fun ScreenStreamScreen(
    onBack: () -> Unit,
    onStart: () -> Unit,
    onStop: () -> Unit
) {
    val running by ScreenStreamBus.running.collectAsStateWithLifecycle()
    val fps by ScreenStreamBus.fps.collectAsStateWithLifecycle()
    val error by ScreenStreamBus.error.collectAsStateWithLifecycle()
    val serverError by ScreenStreamBus.serverError.collectAsStateWithLifecycle()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(CreamBackground)
            .statusBarsPadding()
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(
                    Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "返回",
                    tint = InkPrimary
                )
            }
            Column(Modifier.weight(1f)) {
                Text(
                    "实时屏幕查看",
                    style = MaterialTheme.typography.headlineSmall,
                    color = InkPrimary
                )
                Text(
                    "P2.1 · MediaProjection 帧流 + AI 关键帧",
                    style = MaterialTheme.typography.bodySmall,
                    color = InkSecondary
                )
            }
            PillBadge(if (running) "采集运行中" else "未开始", if (running) MintGreen else SoftOutline)
        }

        Spacer(Modifier.height(12.dp))

        SakuraCard(modifier = Modifier.fillMaxWidth().weight(1f)) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    "在电脑浏览器查看",
                    style = MaterialTheme.typography.titleLarge,
                    color = InkPrimary
                )
                Text(
                    "先执行一次端口转发，然后打开下面的地址。画面只绑定手机本机回环地址，不会进入局域网。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = InkSecondary
                )
                Text(
                    "系统授权时选「共享整个屏幕」；选「共享一个应用」只会拍到 TaskWork 自己。",
                    style = MaterialTheme.typography.bodySmall,
                    color = CoralRed
                )
                Text(
                    "adb forward tcp:8765 tcp:8765",
                    style = MaterialTheme.typography.bodyMedium,
                    fontFamily = FontFamily.Monospace,
                    color = InkPrimary
                )
                Text(
                    "http://127.0.0.1:8765",
                    style = MaterialTheme.typography.titleMedium,
                    fontFamily = FontFamily.Monospace,
                    color = InkPrimary
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    PillBadge(
                        if (fps > 0) "$fps fps" else "等待第一帧",
                        if (fps > 0) MintGreen else SoftOutline
                    )
                    Text(
                        if (running) "帧流已启动" else "点击下方按钮开始",
                        style = MaterialTheme.typography.bodySmall,
                        color = InkSecondary
                    )
                }
                Text(
                    "为什么不在手机内直接预览：整屏采集会把本页也拍进去，形成无限套娃。电脑浏览器拿到的是干净画面；AI 观察步骤会复用这同一路 JPEG 关键帧，并按无障碍树定位元素。",
                    style = MaterialTheme.typography.bodySmall,
                    color = InkSecondary
                )
                Text(
                    "启动后可以直接离开本页去运行任务；采集由前台服务和通知持续维持，只有点「停止实时查看」或通知里的「停止预览」才会结束。",
                    style = MaterialTheme.typography.bodySmall,
                    color = InkSecondary
                )
            }
        }

        Spacer(Modifier.height(10.dp))

        error?.let { message ->
            Text(
                "采集错误：$message",
                style = MaterialTheme.typography.bodySmall,
                color = CoralRed
            )
            Spacer(Modifier.height(6.dp))
        }
        serverError?.let { message ->
            Text(
                "查看服务：$message",
                style = MaterialTheme.typography.bodySmall,
                color = CoralRed
            )
            Spacer(Modifier.height(6.dp))
        }

        if (running) {
            GradientButton("停止实时查看", enabled = true) { onStop() }
        } else {
            GradientButton("开始实时查看", enabled = true) { onStart() }
        }

        Spacer(Modifier.height(8.dp))

        Text(
            "说明：实时帧已接入 AI 观察（约 1–5fps 关键帧，必要时回退系统截图）；动作仍由现有无障碍执行器逐步执行，不做视频级 30fps 推理。",
            style = MaterialTheme.typography.bodySmall,
            color = InkSecondary
        )
    }
}
