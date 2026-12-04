package com.dailyrecord.app.util

import android.app.DownloadManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL

/** 本应用内置版本（发版时由脚本同步） */
const val LOCAL_VERSION = "2.21.2"
const val LOCAL_BUILD = 183

private const val UPDATE_JSON_URL =
    "https://daily-record-updates-v221.app.workbuddy.host/version.json?sharecode=H73H56FD7Q"
private const val HISTORY_JSON_URL =
    "https://daily-record-updates-v221.app.workbuddy.host/history.json?sharecode=H73H56FD7Q"

data class VersionInfo(
    val version: String,
    val buildNumber: Int,
    val changelog: List<String>,
    val apkUrl: String,
    val force: Boolean,
    val minSupported: String,
    val publishedAt: String,
    val apkSize: Long = 0L,
)

data class UpdateCheck(val hasUpdate: Boolean, val info: VersionInfo?)

/** 历史版本日志条目（history.json） */
data class VersionHistory(
    val version: String,
    val buildNumber: Int,
    val publishedAt: String,
    val changelog: List<String>,
    val title: String,
)

/** 原生在线升级：拉取版本清单 + 比较 + 下载 + 拉起系统安装器 */
class UpdateManager(private val context: Context) {

    /** 版本比较：major→minor→patch→buildNumber */
    private fun compare(remote: VersionInfo): Boolean {
        fun parse(v: String) = v.trim().removePrefix("v").split(".").mapNotNull { it.toIntOrNull() }
        val r = parse(remote.version); val l = parse(LOCAL_VERSION)
        for (i in 0..2) {
            val rv = r.getOrNull(i) ?: 0; val lv = l.getOrNull(i) ?: 0
            if (rv > lv) return true
            if (rv < lv) return false
        }
        return remote.buildNumber > LOCAL_BUILD
    }

    /** 拉取线上 version.json，失败返回 null */
    suspend fun load(): VersionInfo? = withContext(Dispatchers.IO) {
        try {
            // 加动态时间戳 + no-cache：CDN 节点会缓存固定 URL 的旧 version.json
            // （曾缓存到 2.13.1 导致新版本检测不到），带时间戳可强制回源拿到最新清单。
            val url = "$UPDATE_JSON_URL&t=${System.currentTimeMillis()}"
            val conn = URL(url).openConnection() as HttpURLConnection
            conn.connectTimeout = 8000
            conn.readTimeout = 8000
            conn.requestMethod = "GET"
            conn.setRequestProperty("Cache-Control", "no-cache")
            conn.setRequestProperty("Pragma", "no-cache")
            if (conn.responseCode != 200) { conn.disconnect(); return@withContext null }
            val text = BufferedReader(InputStreamReader(conn.inputStream)).use { it.readText() }
            conn.disconnect()
            val j = JSONObject(text)
            val arr = j.optJSONArray("changelog")
            val changes = mutableListOf<String>()
            if (arr != null) for (i in 0 until arr.length()) changes.add(arr.optString(i))
            VersionInfo(
                version = j.optString("version", ""),
                buildNumber = j.optInt("buildNumber", 0),
                changelog = changes,
                apkUrl = j.optString("apkUrl", ""),
                force = j.optBoolean("force", false),
                minSupported = j.optString("minSupported", "0.0.0"),
                publishedAt = j.optString("publishedAt", ""),
                apkSize = j.optLong("apkSize", 0L),
            ).takeIf { it.version.isNotBlank() && it.apkUrl.startsWith("http") }
        } catch (e: Exception) {
            null
        }
    }

    suspend fun check(): UpdateCheck = withContext(Dispatchers.IO) {
        val info = load() ?: return@withContext UpdateCheck(false, null)
        UpdateCheck(compare(info), info)
    }

    /** 拉取全部历史版本日志（history.json），失败返回空列表 */
    suspend fun loadHistory(): List<VersionHistory> = withContext(Dispatchers.IO) {
        try {
            val url = "$HISTORY_JSON_URL&t=${System.currentTimeMillis()}"
            val conn = URL(url).openConnection() as HttpURLConnection
            conn.connectTimeout = 8000
            conn.readTimeout = 8000
            conn.requestMethod = "GET"
            conn.setRequestProperty("Cache-Control", "no-cache")
            conn.setRequestProperty("Pragma", "no-cache")
            if (conn.responseCode != 200) { conn.disconnect(); return@withContext emptyList() }
            val text = BufferedReader(InputStreamReader(conn.inputStream)).use { it.readText() }
            conn.disconnect()
            val arr = org.json.JSONArray(text)
            val result = mutableListOf<VersionHistory>()
            for (i in 0 until arr.length()) {
                val j = arr.optJSONObject(i) ?: continue
                val changes = mutableListOf<String>()
                j.optJSONArray("changelog")?.let { ca ->
                    for (k in 0 until ca.length()) changes.add(ca.optString(k))
                }
                result.add(
                    VersionHistory(
                        version = j.optString("version", ""),
                        buildNumber = j.optInt("buildNumber", 0),
                        publishedAt = j.optString("publishedAt", ""),
                        changelog = changes,
                        title = j.optString("title", ""),
                    )
                )
            }
            result.filter { it.version.isNotBlank() }
        } catch (e: Exception) {
            emptyList()
        }
    }

    /** 下载 APK；下载完成后通过广播自动拉起安装。返回 downloadId 供进度查询 */
    fun downloadAndInstall(info: VersionInfo): Long {
        // 下载目标必须是 DownloadManager（系统服务）有权限写入的「外部私有目录」：
        // /sdcard/Android/data/<包名>/files/Download/ —— 仅本 App 可见、卸载即删。
        // 内部私有目录 /data/data/<包名>/cache/ 系统服务无权写入，enqueue 会抛异常导致闪退。
        cleanupCachedApks()
        val dest = apkFile(info)
        if (dest.exists()) dest.delete()

        val request = DownloadManager.Request(Uri.parse(info.apkUrl))
            .setTitle("日常记录 ${info.version}")
            .setDescription("正在下载更新包…")
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setDestinationUri(Uri.fromFile(dest))
            .setAllowedOverMetered(true)
            .setAllowedOverRoaming(true)

        val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        // 兜底：任何 enqueue 异常（存储不可用/路径无权限等）都不让 App 崩溃，返回 -1 交给上层提示
        val downloadId = try { dm.enqueue(request) } catch (e: Exception) { return -1L }

        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context, intent: Intent) {
                val id = intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1L)
                if (id != downloadId) return
                try { ctx.unregisterReceiver(this) } catch (e: Exception) {}
                // 不在此处直接拉起安装：交由 ViewModel 轮询在进度动画展示完整后再安装。
                // 若 App 进程已被杀，DownloadManager 系统通知栏会提示用户点击安装（VISIBILITY_VISIBLE_NOTIFY_COMPLETED）。
            }
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.registerReceiver(receiver, IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE), Context.RECEIVER_NOT_EXPORTED)
            } else {
                context.registerReceiver(receiver, IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE))
            }
        } catch (e: Exception) {}
        return downloadId
    }

    /** 更新包目录：应用「外部私有目录」（DownloadManager 有写权限，仅本 App 可见，卸载即删） */
    private fun cacheUpdateDir(): java.io.File =
        context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)!!.apply { if (!exists()) mkdirs() }

    /**
     * 清理已缓存的更新包（APP 启动时调用）。
     * 只删除「已下载完成/失败」的 APK；正在下载中的任务跳过，避免破坏进行中的下载。
     * 这样安装成功或用户取消安装后，下次冷启动即自动清除缓存。
     */
    fun cleanupCachedApks() {
        val dir = cacheUpdateDir()
        val activePaths = mutableSetOf<String>()
        try {
            val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            val q = DownloadManager.Query().setFilterByStatus(
                DownloadManager.STATUS_RUNNING or DownloadManager.STATUS_PENDING or DownloadManager.STATUS_PAUSED
            )
            dm.query(q).use { cursor ->
                val idx = cursor.getColumnIndex(DownloadManager.COLUMN_LOCAL_URI)
                if (idx >= 0) while (cursor.moveToNext()) {
                    cursor.getString(idx)?.let { uriStr ->
                        val p = try { Uri.parse(uriStr).path } catch (e: Exception) { null }
                        if (!p.isNullOrBlank()) activePaths.add(p)
                    }
                }
            }
        } catch (e: Exception) { /* 查询失败则按全部已完成处理 */ }
        dir.listFiles { f -> f.name.startsWith("daily-record-v") && f.name.endsWith("-release.apk") }
            ?.forEach { f ->
                if (f.absolutePath !in activePaths) runCatching { f.delete() }
            }
    }

    /** 下载目标文件 */
    fun apkFile(info: VersionInfo): java.io.File =
        java.io.File(cacheUpdateDir(), "daily-record-v${info.version}-release.apk")

    /**
     * 查询下载进度。返回 0..100；-1=失败/未知；100=完成。
     * 状态：SUCCESSFUL→100，FAILED→-1，RUNNING/PENDING→按字节比例。
     */
    fun queryProgress(downloadId: Long): Int = try {
        val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        val q = DownloadManager.Query().setFilterById(downloadId)
        val c = dm.query(q)
        var result = -1
        c.use { cursor ->
            if (cursor.moveToFirst()) {
                val statusIdx = cursor.getColumnIndex(DownloadManager.COLUMN_STATUS)
                val status = if (statusIdx >= 0) cursor.getInt(statusIdx) else -1
                when (status) {
                    DownloadManager.STATUS_SUCCESSFUL -> result = 100
                    DownloadManager.STATUS_FAILED -> result = -1
                    DownloadManager.STATUS_RUNNING, DownloadManager.STATUS_PENDING, DownloadManager.STATUS_PAUSED -> {
                        val bytesIdx = cursor.getColumnIndex(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)
                        val totalIdx = cursor.getColumnIndex(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)
                        val bytes = if (bytesIdx >= 0) cursor.getLong(bytesIdx) else 0L
                        val total = if (totalIdx >= 0) cursor.getLong(totalIdx) else 0L
                        result = if (total > 0) ((bytes * 100) / total).coerceIn(0, 99).toInt() else 0
                    }
                }
            }
        }
        result
    } catch (e: Exception) { -1 }

    /** 取消尚未完成的下载（用户关闭更新弹窗时调用），避免后台任务残留与重复下载 */
    fun cancelDownload(downloadId: Long) {
        if (downloadId <= 0) return
        try {
            val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            dm.remove(downloadId)
        } catch (e: Exception) {}
    }

    /** 拉起系统安装器（覆盖安装需同签名）。返回是否成功拉起 */
    fun installApk(context: Context, apk: java.io.File): Boolean {
        if (!apk.exists()) return false
        return try {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apk)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (intent.resolveActivity(context.packageManager) != null) {
                context.startActivity(intent)
                true
            } else false
        } catch (e: Exception) {
            false
        }
    }

    /** 是否可安装未知来源应用（Android 8+） */
    fun canInstallUnknownApps(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.O || context.packageManager.canRequestPackageInstalls()
}
