package com.dailyrecord.app.ui

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.lifecycleScope
import com.dailyrecord.app.data.AppDatabase
import com.dailyrecord.app.data.CountdownEntity
import com.dailyrecord.app.data.isArchived
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 桌面卡片配置页：添加卡片时选择要显示的倒数日 */
class WidgetConfigActivity : ComponentActivity() {
    private var widgetId = AppWidgetManager.INVALID_APPWIDGET_ID

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // 取消则不留空卡片
        setResult(RESULT_CANCELED, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId))
        widgetId = intent?.extras?.getInt(
            AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID,
        ) ?: AppWidgetManager.INVALID_APPWIDGET_ID
        if (widgetId == AppWidgetManager.INVALID_APPWIDGET_ID) { finish(); return }

        var items by mutableStateOf<List<CountdownEntity>>(emptyList())
        lifecycleScope.launch {
            val db = AppDatabase.get(this@WidgetConfigActivity)
            items = withContext(Dispatchers.IO) { db.countdownDao().all().first() }
                .filterNot { it.isArchived() }
        }

        setContent {
            DailyRecordTheme {
                WidgetConfigScreen(items = items, onPick = { pick(it) }, onCancel = { finish() })
            }
        }
    }

    private fun pick(item: CountdownEntity) {
        // 三处都写，确保任何 ROM 上 widget 都能读到选择
        WidgetPrefs.setCountdownId(this, widgetId, item.id)
        WidgetPrefs.setLastSelected(this, item.id)
        lifecycleScope.launch {
            val glanceId = androidx.glance.appwidget.AppWidgetId(widgetId)
            CountdownWidget().update(this@WidgetConfigActivity, glanceId)
            val result = Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
            setResult(RESULT_OK, result)
            finish()
        }
    }
}

@Composable
private fun WidgetConfigScreen(
    items: List<CountdownEntity>,
    onPick: (CountdownEntity) -> Unit,
    onCancel: () -> Unit,
) {
    val t = LocalTokens.current
    Column(
        Modifier.fillMaxSize().background(t.Background).statusBarsPadding().padding(horizontal = 18.dp),
    ) {
        Spacer(Modifier.height(16.dp))
        Text("选择要显示的倒数日", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = t.Text)
        Spacer(Modifier.height(6.dp))
        Text("添加后可在桌面点击卡片直达详情", fontSize = 13.sp, color = t.TextSecondary)
        Spacer(Modifier.height(16.dp))
        Column(Modifier.fillMaxSize().weight(1f).verticalScroll(rememberScrollState())) {
            if (items.isEmpty()) {
                Text("还没有倒数日，请先在 App 里添加一个", fontSize = 14.sp, color = t.TextSecondary, modifier = Modifier.padding(top = 24.dp))
            } else {
                items.forEach { item ->
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(t.GlassStrong)
                            .clickable { onPick(item) }.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.size(8.dp).clip(RoundedCornerShape(50)).background(parseTone(item.tone)))
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(item.title, fontSize = 15.sp, fontWeight = FontWeight.Medium, color = t.Text, maxLines = 1)
                            Text(item.targetDate, fontSize = 12.sp, color = t.TextSecondary)
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        Text("取消", fontSize = 14.sp, color = t.TextSecondary, modifier = Modifier.align(Alignment.CenterHorizontally).clickable { onCancel() }.padding(12.dp))
        Spacer(Modifier.height(20.dp))
    }
}
