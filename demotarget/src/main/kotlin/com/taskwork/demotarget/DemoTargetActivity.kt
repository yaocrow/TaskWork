package com.taskwork.demotarget

import android.content.Intent
import android.os.Bundle
import android.view.inputmethod.InputMethodManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

/**
 * Safe, self-contained target for Stage 2 accessibility testing. It exposes every control
 * type the actuator must handle: a click button, a long-press target, a text field and a
 * scrollable list. No real payment/banking app is involved.
 */
class DemoTargetActivity : ComponentActivity() {

    private var resetVersion by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = lightColorScheme()) {
                Surface(modifier = Modifier.fillMaxSize()) {
                    DemoContent(resetVersion)
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.action == RESET_ACTION) {
            hideIme()
            // Recreate instead of only resetting Compose state. An in-place reset can leave
            // stale semantics text in the accessibility tree, so a second self-test reads
            // the old counter even though the click handler already ran. A fresh Activity
            // gives the tree a clean, consistent snapshot every run.
            recreate()
        }
    }

    private fun hideIme() {
        currentFocus?.clearFocus()
        window.decorView.clearFocus()
        getSystemService(InputMethodManager::class.java)
            ?.hideSoftInputFromWindow(window.decorView.windowToken, 0)
    }

    companion object {
        /** Sent by TaskWork's device self-test to clear counters, text and scroll state. */
        const val RESET_ACTION = "com.taskwork.demotarget.RESET"
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DemoContent(resetVersion: Int) {
    var clickCount by remember(resetVersion) { mutableIntStateOf(0) }
    var driftClickCount by remember(resetVersion) { mutableIntStateOf(0) }
    var listClickCount by remember(resetVersion) { mutableIntStateOf(0) }
    var longClickCount by remember(resetVersion) { mutableIntStateOf(0) }
    var input by remember(resetVersion) { mutableStateOf("") }
    val rows = remember { (1..60).map { "列表条目 $it" } }
    val listState = rememberLazyListState()

    LaunchedEffect(resetVersion) {
        listState.scrollToItem(0)
    }

    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item { Spacer(Modifier.height(8.dp)) }

        item {
            Text("TaskWork 操控测试目标", style = MaterialTheme.typography.headlineSmall)
        }

        item {
            val context = LocalContext.current
            Button(
                onClick = { context.startActivity(Intent(context, CanvasCounterActivity::class.java)) },
                modifier = Modifier.fillMaxWidth().height(48.dp)
            ) {
                Text("打开 Canvas 计数页")
            }
        }

        item {
            Button(
                onClick = { clickCount++ },
                modifier = Modifier.fillMaxWidth().height(48.dp)
            ) {
                Text("点击按钮（已点击 $clickCount 次）")
            }
        }

        item {
            // Moves horizontally after every click so repeated taps cannot rely on one stale
            // coordinate. The label still identifies the same control for accessibility.
            Button(
                onClick = { driftClickCount++ },
                modifier = Modifier
                    .offset(x = ((driftClickCount % 3) * 60).dp)
                    .fillMaxWidth(0.62f)
                    .height(48.dp)
            ) {
                Text("漂移按钮（已点击 $driftClickCount 次）")
            }
        }

        item {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .combinedClickable(
                        onClick = {},
                        onLongClick = { longClickCount++ }
                    )
            ) {
                Text(
                    "长按此区域（已长按 $longClickCount 次）",
                    modifier = Modifier.padding(20.dp),
                    style = MaterialTheme.typography.titleMedium
                )
            }
        }

        item {
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                label = { Text("普通文本输入框") },
                modifier = Modifier.fillMaxWidth()
            )
        }

        item {
            Text(
                "下方为可滚动列表（滚动/滑动测试）",
                style = MaterialTheme.typography.titleMedium
            )
        }

        item {
            Text(
                "列表点击次数（任意条目）：$listClickCount",
                style = MaterialTheme.typography.titleMedium
            )
        }

        items(rows) { row ->
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { listClickCount++ }
            ) {
                Text(row, modifier = Modifier.padding(16.dp))
            }
        }

        item { Spacer(Modifier.size(12.dp)) }
    }
}
