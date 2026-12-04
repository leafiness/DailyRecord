package com.dailyrecord.app.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.io.IOException

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

data class AppSettings(
    val themeMode: String = "dark",          // follow_system / light / dark
    val accentColor: String = "",            // 空 = 默认冷靛蓝 #4F6BED
    val uiMaterial: String = "classic",      // classic=经典毛玻璃 / crystal=晶透磨砂（COUI 实时模糊）
    val privacyOn: Boolean = false,
    val autoLockEnabled: Boolean = false,
    val lockPin: String = "",                // 4 位数字密码（明文存本地偏好，轻量私密 App）
    val lockMethod: String = "pin",          // pin=密码 / biometric=系统指纹（失败回落密码）
    val lockDelaySec: Int = 0,               // 切到后台多久后上锁，0=立即
    val autoHideNav: Boolean = true,          // 上滑自动隐藏底部导航栏
    val lastUpdateCheckAt: Long = 0L,
)

class SettingsRepository(private val context: Context) {
    private object Keys {
        val THEME = stringPreferencesKey("theme_mode")
        val ACCENT = stringPreferencesKey("accent_color")
        val MATERIAL = stringPreferencesKey("ui_material")
        val PRIVACY = booleanPreferencesKey("privacy_on")
        val AUTO_LOCK = booleanPreferencesKey("auto_lock")
        val PIN = stringPreferencesKey("lock_pin")
        val LOCK_METHOD = stringPreferencesKey("lock_method")
        val LOCK_DELAY = intPreferencesKey("lock_delay_sec")
        val AUTO_HIDE_NAV = booleanPreferencesKey("auto_hide_nav")
        val LAST_CHECK = androidx.datastore.preferences.core.longPreferencesKey("last_update_check")
        val TAGS_SEEDED = booleanPreferencesKey("tags_seeded")
        val CATS_SEEDED = booleanPreferencesKey("categories_seeded")
    }

    val settings: Flow<AppSettings> = context.settingsDataStore.data
        .catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }
        .map { p ->
            AppSettings(
                themeMode = p[Keys.THEME] ?: "dark",
                accentColor = p[Keys.ACCENT] ?: "",
                uiMaterial = p[Keys.MATERIAL] ?: "classic",
                privacyOn = p[Keys.PRIVACY] ?: false,
                autoLockEnabled = p[Keys.AUTO_LOCK] ?: false,
                lockPin = p[Keys.PIN] ?: "",
                lockMethod = p[Keys.LOCK_METHOD] ?: "pin",
                lockDelaySec = p[Keys.LOCK_DELAY] ?: 0,
                autoHideNav = p[Keys.AUTO_HIDE_NAV] ?: true,
                lastUpdateCheckAt = p[Keys.LAST_CHECK] ?: 0L,
            )
        }

    suspend fun setTheme(mode: String) = context.settingsDataStore.edit { it[Keys.THEME] = mode }
    suspend fun setAccent(color: String) = context.settingsDataStore.edit { it[Keys.ACCENT] = color }
    suspend fun setMaterial(material: String) = context.settingsDataStore.edit { it[Keys.MATERIAL] = material }
    suspend fun setPrivacy(on: Boolean) = context.settingsDataStore.edit { it[Keys.PRIVACY] = on }
    suspend fun setAutoLock(on: Boolean) = context.settingsDataStore.edit { it[Keys.AUTO_LOCK] = on }
    suspend fun setPin(pin: String) = context.settingsDataStore.edit { it[Keys.PIN] = pin }
    suspend fun setLockMethod(method: String) = context.settingsDataStore.edit { it[Keys.LOCK_METHOD] = method }
    suspend fun setLockDelay(sec: Int) = context.settingsDataStore.edit { it[Keys.LOCK_DELAY] = sec.coerceIn(0, 86400) }
    suspend fun setAutoHideNav(on: Boolean) = context.settingsDataStore.edit { it[Keys.AUTO_HIDE_NAV] = on }
    suspend fun setLastCheck(ts: Long) = context.settingsDataStore.edit { it[Keys.LAST_CHECK] = ts }

    /** 内置标签/分类只在首次安装播种一次；全部删光后重启不会再加回来 */
    suspend fun seeded(key: String): Boolean = context.settingsDataStore.data.first().let { p ->
        when (key) {
            "tags" -> p[Keys.TAGS_SEEDED] ?: false
            else -> p[Keys.CATS_SEEDED] ?: false
        }
    }

    suspend fun markSeeded(key: String) = context.settingsDataStore.edit { p ->
        if (key == "tags") p[Keys.TAGS_SEEDED] = true else p[Keys.CATS_SEEDED] = true
    }

    /** 恢复初始状态：清空数据后允许下次启动重新播种内置标签/分类 */
    suspend fun resetSeeded() = context.settingsDataStore.edit { p ->
        p.remove(Keys.TAGS_SEEDED)
        p.remove(Keys.CATS_SEEDED)
    }
}
