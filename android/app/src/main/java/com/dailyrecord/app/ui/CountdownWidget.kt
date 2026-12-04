package com.dailyrecord.app.ui

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.LocalContext
import androidx.glance.action.clickable
import androidx.glance.appwidget.AppWidgetId
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.*
import androidx.glance.text.*
import androidx.glance.unit.ColorProvider
import com.dailyrecord.app.MainActivity
import com.dailyrecord.app.data.AppDatabase
import com.dailyrecord.app.data.CountdownEntity
import com.dailyrecord.app.data.SettingsRepository
import com.dailyrecord.app.data.isArchived
import com.dailyrecord.app.ui.screens.heroViewOf
import com.dailyrecord.app.util.Notifier
import com.dailyrecord.app.util.RecurrenceEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.time.LocalDate

/** 每个桌面卡片实例记住用户选择的倒数日（appWidgetId 数字 -> countdownId） */
object WidgetPrefs {
    private const val NAME = "countdown_widget_prefs"
    private fun prefs(context: Context): SharedPreferences =
        context.getSharedPreferences(NAME, Context.MODE_PRIVATE)

    fun getCountdownId(context: Context, appWidgetId: Int): String? =
        prefs(context).getString("id_$appWidgetId", null)

    fun setCountdownId(context: Context, appWidgetId: Int, countdownId: String) {
        prefs(context).edit().putString("id_$appWidgetId", countdownId).commit()
    }

    fun remove(context: Context, appWidgetId: Int) {
        prefs(context).edit().remove("id_$appWidgetId").apply()
    }

    fun setLastSelected(context: Context, countdownId: String) {
        prefs(context).edit().putString("last_selected", countdownId).commit()
    }

    fun getLastSelected(context: Context): String? =
        prefs(context).getString("last_selected", null)
}

/** 桌面倒数日卡片：与应用内 HeroCard 同款结构，点击直达详情页 */
class CountdownWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val db = AppDatabase.get(context)
        // 归档项不在桌面上露出；选中项被归档时也按下面的回落逻辑切到非归档项
        val items = withContext(Dispatchers.IO) { db.countdownDao().all().first() }
            .filterNot { it.isArchived() }
        val privacyOn = withContext(Dispatchers.IO) { SettingsRepository(context).settings.first().privacyOn }

        val appWidgetId = (id as? AppWidgetId)?.appWidgetId ?: -1
        var selectedId = WidgetPrefs.getCountdownId(context, appWidgetId)
        // 当前选择失效（已删除/已归档）时回落到 lastSelected；lastSelected 也失效则显示空态
        if (items.none { it.id == selectedId }) selectedId = WidgetPrefs.getLastSelected(context)

        val item = items.firstOrNull { it.id == selectedId }
        val today = LocalDate.now()
        // 与应用内共用同一套场景逻辑，保证文案/字段/配色口径完全一致
        val view = item?.let { heroViewOf(it, RecurrenceEngine.anchorFor(it, today), privacyOn, today) }

        provideContent {
            if (item == null || view == null) {
                WidgetEmpty(appWidgetId)
            } else {
                WidgetContent(context, item, view)
            }
        }
    }
}

/** 空态卡片：点击打开配置页选择倒数日 */
@Composable
private fun WidgetEmpty(appWidgetId: Int) {
    val context = LocalContext.current
    val configIntent = Intent(context, WidgetConfigActivity::class.java).apply {
        putExtra(android.appwidget.AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
    }
    Column(
        modifier = GlanceModifier.fillMaxSize().background(ColorProvider(androidx.compose.ui.graphics.Color(0xFF4F6BED.toInt())))
            .padding(12.dp).clickable(actionStartActivity(configIntent)),
        verticalAlignment = Alignment.CenterVertically,
        horizontalAlignment = Alignment.Horizontal.CenterHorizontally,
    ) {
        Text("点击选择倒数日", style = TextStyle(color = ColorProvider(androidx.compose.ui.graphics.Color.White), fontSize = 14.sp))
    }
}

/**
 * 按应用内 HeroCard 结构渲染：
 * 顶部胶囊标签 + 年份锚点 → 主行（引导/标题 + 大数字）→ 分割线 → 底部两列信息。
 * Glance 不支持 AnnotatedString 混排与渐变，用分段 Text + 主题纯色近似。
 */
@Composable
private fun WidgetContent(context: Context, item: CountdownEntity, view: com.dailyrecord.app.ui.screens.HeroView) {
    val base = if (view.tone == com.dailyrecord.app.ui.screens.HeroTone.ENDED)
        androidx.compose.ui.graphics.Color(0xFF888780.toInt())
    else view.tintColor
    val white = ColorProvider(androidx.compose.ui.graphics.Color.White)

    val openIntent = Intent(context, MainActivity::class.java).apply {
        putExtra(Notifier.EXTRA_COUNTDOWN_ID, item.id)
        flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
    }

    Column(
        modifier = GlanceModifier.fillMaxSize().background(ColorProvider(base)).padding(12.dp)
            .clickable(actionStartActivity(openIntent)),
        verticalAlignment = Alignment.Vertical.Top,
    ) {
        // 顶部：胶囊标签 + 年份锚点
        Row(
            modifier = GlanceModifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                view.tag,
                style = TextStyle(color = white, fontSize = 12.sp, fontWeight = FontWeight.Medium),
                modifier = GlanceModifier.background(ColorProvider(androidx.compose.ui.graphics.Color(0x33FFFFFF.toInt())))
                    .padding(horizontal = 8.dp, vertical = 3.dp),
            )
            Spacer(GlanceModifier.width(6.dp))
            Box(GlanceModifier.defaultWeight()) {}
            Text(view.meta, style = TextStyle(color = ColorProvider(androidx.compose.ui.graphics.Color(0xBFFFFFFF.toInt())), fontSize = 12.sp))
        }
        Spacer(GlanceModifier.height(8.dp))
        // 主行：引导 + 标题（加粗）+ 大数字
        Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = GlanceModifier.defaultWeight()) {
                Text(
                    view.leadBefore + view.leadTitle + view.leadAfter,
                    style = TextStyle(color = white, fontSize = 16.sp, fontWeight = FontWeight.Bold),
                    maxLines = 2,
                )
            }
            if (view.days.isNotEmpty()) {
                Spacer(GlanceModifier.width(6.dp))
                Text(view.days, style = TextStyle(color = white, fontSize = 34.sp, fontWeight = FontWeight.Bold))
                Spacer(GlanceModifier.width(4.dp))
                Text("天", style = TextStyle(color = white, fontSize = 15.sp))
            }
        }
        Spacer(GlanceModifier.height(8.dp))
        // 分割线
        Box(GlanceModifier.fillMaxWidth().height(1.dp).background(ColorProvider(androidx.compose.ui.graphics.Color(0x40FFFFFF.toInt())))) {}
        Spacer(GlanceModifier.height(6.dp))
        // 底部两列
        Row(modifier = GlanceModifier.fillMaxWidth()) {
            Column(modifier = GlanceModifier.defaultWeight()) {
                Text(view.leftLabel, style = TextStyle(color = ColorProvider(androidx.compose.ui.graphics.Color(0xB3FFFFFF.toInt())), fontSize = 12.sp), maxLines = 1)
                Spacer(GlanceModifier.height(2.dp))
                Text(view.leftValue, style = TextStyle(color = white, fontSize = 14.sp), maxLines = 1)
            }
            Column(modifier = GlanceModifier.defaultWeight()) {
                Text(view.rightLabel, style = TextStyle(color = ColorProvider(androidx.compose.ui.graphics.Color(0xB3FFFFFF.toInt())), fontSize = 12.sp), maxLines = 1)
                Spacer(GlanceModifier.height(2.dp))
                Text(view.rightValue, style = TextStyle(color = white, fontSize = 14.sp), maxLines = 1)
            }
        }
    }
}

class CountdownWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = CountdownWidget()
}
