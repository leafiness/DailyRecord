package com.dailyrecord.app

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.room.withTransaction
import androidx.lifecycle.viewModelScope
import com.dailyrecord.app.data.AppDatabase
import com.dailyrecord.app.data.AppSettings
import com.dailyrecord.app.data.Archive
import com.dailyrecord.app.data.CountdownEntity
import com.dailyrecord.app.data.CategoryEntity
import com.dailyrecord.app.data.DEFAULT_DISPLAY_TYPE
import com.dailyrecord.app.data.displayTypeLiteral
import com.dailyrecord.app.data.isArchived
import com.dailyrecord.app.data.isArchiveCategory
import com.dailyrecord.app.data.isUiEnded
import com.dailyrecord.app.data.Crypto
import com.dailyrecord.app.data.RecordEntity
import com.dailyrecord.app.data.PeriodEntity
import com.dailyrecord.app.data.SettingsRepository
import com.dailyrecord.app.data.TagEntity
import com.dailyrecord.app.util.Anchor
import com.dailyrecord.app.util.LOCAL_VERSION
import com.dailyrecord.app.util.RecurrenceEngine
import com.dailyrecord.app.util.UpdateCheck
import com.dailyrecord.app.util.UpdateManager
import com.dailyrecord.app.util.VersionInfo
import com.dailyrecord.app.util.XlsxSheet
import com.dailyrecord.app.util.XlsxWriter
import com.dailyrecord.app.util.deviceId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import androidx.glance.appwidget.updateAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.util.UUID

/** 倒数日计算结果 */
data class DayInfo(val valid: Boolean, val days: Int, val isFuture: Boolean, val isToday: Boolean)

/** 待确认导入的数据：先解析预览，用户确认后才写库 */
data class ImportPayload(
    val countdowns: List<CountdownEntity> = emptyList(),
    val records: List<RecordEntity> = emptyList(),
    val tags: List<TagEntity> = emptyList(),
    val categories: List<CategoryEntity> = emptyList(),
    val periods: List<PeriodEntity> = emptyList(),
)

class AppViewModel(app: Application) : AndroidViewModel(app) {
    private val db = AppDatabase.get(app)
    private val settingsRepo = SettingsRepository(app)
    /** 设备标识只在初始化时读一次，避免每次加解密都跨进程查询 Settings.Secure */
    private val deviceKey = deviceId(app)

    val countdowns: StateFlow<List<CountdownEntity>> = db.countdownDao().all()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val records: StateFlow<List<RecordEntity>> = db.recordDao().all()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val tags: StateFlow<List<TagEntity>> = db.tagDao().all()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val categories: StateFlow<List<CategoryEntity>> = db.categoryDao().all()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val periods: StateFlow<List<PeriodEntity>> = db.periodDao().all()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val settings: StateFlow<AppSettings> = settingsRepo.settings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AppSettings())

    /**
     * 今天的内存时钟：重复规则双锚点随它刷新，跨零点只改内存、绝不写库滚动 targetDate。
     * 冷启动取初值，回前台立即刷新，常驻期间每分钟 tick。
     */
    private val _today = MutableStateFlow(LocalDate.now())
    val today: StateFlow<LocalDate> = _today.asStateFlow()

    /** toast 信息：message + 触发控件顶边 Y（px，相对全屏）。anchorTopY=null 表示无固定触发点，居中显示。
     *  id 自增保证每次提示都是不同对象——StateFlow 对 equals 相同的连续值不发射，
     *  否则重复点同一按钮（相同文案+相同锚点）时第二次提示不会显示。 */
    data class ToastInfo(val message: String, val anchorTopY: Float? = null, val id: Long = 0L)
    private val _toast = MutableStateFlow<ToastInfo?>(null)
    val toast: StateFlow<ToastInfo?> = _toast.asStateFlow()
    private var toastSeq = 0L
    private val _isLocked = MutableStateFlow(false)
    val isLocked: StateFlow<Boolean> = _isLocked.asStateFlow()
    /** 设置读取完成前不渲染内容，避免冷启动时先闪一下数据再盖上锁屏 */
    private val _bootReady = MutableStateFlow(false)
    val bootReady: StateFlow<Boolean> = _bootReady.asStateFlow()

    /**
     * 主动跳转系统界面（选择保存位置/安装器）时，短时间内不计为“离开应用”。
     * 用带有效期的截止时间而不是裸布尔，避免用户取消选择器后标志残留、下次真正退后台时漏锁。
     */
    @Volatile private var suppressLockUntil = 0L
    /** 用于避免异步读取设置期间恰好回到前台，导致前台被误锁 */
    @Volatile private var appInForeground = true
    /** 后台延时上锁的计时任务 */
    private var lockJob: kotlinx.coroutines.Job? = null
    /** 更新下载任务与轮询协程：关闭弹窗时一并取消，避免重复下载/意外拉起安装 */
    private var downloadJob: kotlinx.coroutines.Job? = null
    private var activeDownloadId = -1L

    private val updateManager = UpdateManager(app)
    private val _update = MutableStateFlow(UpdateCheck(false, null))
    val update: StateFlow<UpdateCheck> = _update.asStateFlow()
    private val _updateSheet = MutableStateFlow(false)
    val updateSheet: StateFlow<Boolean> = _updateSheet.asStateFlow()
    private val _updateProgress = MutableStateFlow(-1)   // -1=未下载, 0..100
    val updateProgress: StateFlow<Int> = _updateProgress.asStateFlow()
    /** 关于页展示的当前线上版本更新日志 */
    private val _aboutChangelog = MutableStateFlow<List<String>>(emptyList())
    val aboutChangelog: StateFlow<List<String>> = _aboutChangelog.asStateFlow()
    /** 通知点击请求跳转的倒数日 id（AppRoot 消费后清除） */
    private val _pendingOpenDetail = MutableStateFlow<String?>(null)
    val pendingOpenDetail: StateFlow<String?> = _pendingOpenDetail.asStateFlow()
    /** 应用内提醒弹窗：冷启动时到期的倒数日列表（空则不弹） */
    private val _pendingReminders = MutableStateFlow<List<CountdownEntity>>(emptyList())
    val pendingReminders: StateFlow<List<CountdownEntity>> = _pendingReminders.asStateFlow()

    fun loadAboutChangelog() = viewModelScope.launch {
        _aboutChangelog.value = updateManager.load()?.changelog ?: emptyList()
    }

    init {
        Crypto.init(deviceKey)
        viewModelScope.launch {
            // 只在首次安装播种内置标签；用户全部删除后不再自动加回
            if (!settingsRepo.seeded("tags")) {
                if (tags.first().isEmpty()) {
                    val now = System.currentTimeMillis()
                    db.tagDao().insertAll(
                        listOf(
                            TagEntity("tag-home", "居家", "#4F6BED", now),
                            TagEntity("tag-romantic", "浪漫", "#7C8FE8", now),
                            TagEntity("tag-weekend", "周末", "#4A9BE8", now),
                            TagEntity("tag-anniv", "纪念日", "#3FB9A8", now),
                        ),
                    )
                }
                settingsRepo.markSeeded("tags")
            }
            // 内置分类同样只播种一次（迁移升级的库已由 migration 插入）
            if (!settingsRepo.seeded("categories")) {
                if (categories.first().isEmpty()) {
                    val now = System.currentTimeMillis()
                    db.categoryDao().insertAll(
                        listOf(
                            CategoryEntity("builtin-0", "生活", "🏠", "#4A9BE8", now),
                            CategoryEntity("builtin-1", "工作", "💼", "#7C8FE8", now),
                            CategoryEntity("builtin-2", "节日", "🎉", "#E5A23D", now),
                            CategoryEntity("builtin-3", "纪念日", "❤️", "#4F6BED", now),
                        ),
                    )
                }
                settingsRepo.markSeeded("categories")
            }
            // 归档分类不依赖内置分类的 seeded 标记：老库升级后也必须幂等补种
            ensureArchiveCategory()
        }
        // 冷启动按真实设置决定是否需要解锁。
        // 必须读 DataStore 上游：settings 这个 StateFlow 初始值是默认 AppSettings()，
        // 直接用 settings.first() 会拿到未加载的默认值，导致应用锁被绕过。
        viewModelScope.launch {
            val s = settingsRepo.settings.first()
            _isLocked.value = s.autoLockEnabled && s.lockPin.isNotEmpty()
            _bootReady.value = true
        }
        // 分钟循环：平时只 tick 内存时钟、不查库；只有日期真正变化（跨零点）才扫描自动归档，
        // 保证常驻 App 的结束态条目也能被归档，同时避免每分钟一次全表扫描。
        viewModelScope.launch {
            while (true) {
                val now = LocalDate.now()
                if (now != _today.value) {
                    _today.value = now
                    autoArchiveEnded(now)
                }
                delay(60_000L)
            }
        }
        // 冷启动严格串行：先归档刚结束的条目，再重新查库算提醒。
        // 若并发执行，刚跨零点变结束的条目会先发一次提醒再被归档，属于误提醒。
        // 必须直接查库：countdowns 是 WhileSubscribed + emptyList 初值，冷启动无人收集时 first() 会立刻拿到空表。
        viewModelScope.launch {
            val today = LocalDate.now()
            autoArchiveEnded(today)
            val items = withContext(Dispatchers.IO) { db.countdownDao().all().first() }
            com.dailyrecord.app.util.Notifier.checkAndNotify(getApplication(), items)
            // 应用内提醒弹窗：同一口径筛出到期项（前 3 条），冷启动弹一次
            val due = com.dailyrecord.app.util.Notifier.dueItems(items, today).take(3)
            if (due.isNotEmpty()) _pendingReminders.value = due
        }
    }

    /** 通用提示：无固定触发控件（含异步操作结果），toast 在屏幕正中央显示 */
    fun showToast(msg: String) { _toast.value = ToastInfo(msg, null, ++toastSeq) }
    /** 兼容旧调用：同 showToast，居中显示 */
    fun showToastAt(msg: String) { _toast.value = ToastInfo(msg, null, ++toastSeq) }
    /** 触发控件明确的提示：toast 底边严格显示在控件顶边上方（空间不足则在下方） */
    fun showToastAbove(msg: String, anchorTopY: Float) { _toast.value = ToastInfo(msg, anchorTopY, ++toastSeq) }
    fun clearToast() { _toast.value = null }
    /** 通知点击/外部请求跳转详情页 */
    fun requestOpenDetail(id: String) { _pendingOpenDetail.value = id }
    fun consumeOpenDetail() { _pendingOpenDetail.value = null }
    /** 关闭应用内提醒弹窗（本次会话不再弹） */
    fun dismissReminders() { _pendingReminders.value = emptyList() }
    /** 不再提醒：将该倒数日的提醒天数置 0 并写库，同时从待弹列表移除 */
    fun disableReminder(id: String) = viewModelScope.launch(Dispatchers.IO) {
        db.countdownDao().byId(id)?.let { db.countdownDao().update(it.copy(remindDays = 0)) }
        refreshWidgets()
        _pendingReminders.value = _pendingReminders.value.filterNot { it.id == id }
    }

    /**
     * 幂等播种归档分类：老库升级上来时 categories 表没有归档行，
     * 因此不能依赖内置分类的 seeded 标记，每次启动都按固定 id 检查后补种。
     * 判重与写入放在同一事务内，避免与 clearAllData 的自愈调用并发产生重复行。
     */
    private suspend fun ensureArchiveCategory() = withContext(Dispatchers.IO) {
        db.withTransaction {
            if (db.categoryDao().all().first().none { it.isArchiveCategory() }) {
                db.categoryDao().insert(
                    CategoryEntity(
                        id = Archive.CATEGORY_ID,
                        name = Archive.CATEGORY_NAME,
                        icon = Archive.ICON_KEY,
                        color = Archive.COLOR,
                        createdAt = System.currentTimeMillis(),
                    ),
                )
            }
        }
    }

    /**
     * 只改倒数日的 category 一列，完整保留 sortOrder / 备注 / 重复规则等原有字段。
     * 归档与移出归档共用同一入口，避免两条路径写出不一致的数据。
     */
    fun setCountdownCategory(id: String, name: String) = viewModelScope.launch(Dispatchers.IO) {
        val item = db.countdownDao().byId(id)
        if (item == null) {
            showToast("倒数日不存在或已删除")
            return@launch
        }
        if (item.category != name) {
            db.countdownDao().update(item.copy(category = name))
            refreshWidgets()
        }
        showToast(if (name == Archive.CATEGORY_NAME) "已归档" else "已移出归档")
    }

    /** 归档倒数日 */
    fun archiveCountdown(id: String) = setCountdownCategory(id, Archive.CATEGORY_NAME)

    /** 移出归档：targetName 是恢复到的目标分类名称（可为空字符串表示未分类） */
    fun unarchiveCountdown(id: String, targetName: String) = setCountdownCategory(id, targetName)

    /**
     * 结束态自动归档：把 UI 上明确显示「已结束」且尚未归档的倒数日移入归档分类。
     *
     * 不加标记列，防重入靠交互约束：归档区移出时若仍是 UI 结束态会拒绝移出（由列表页实现）。
     * 因此这里只按 category != 归档 判定，重复扫描同一条目只会重复写同一个值，不产生副作用。
     * 批量处理只刷新一次卡片、只提示一次，避免逐条 toast 刷屏。
     */
    suspend fun autoArchiveEnded(today: LocalDate) = withContext(Dispatchers.IO) {
        val candidates = db.countdownDao().all().first().filter {
            !it.isArchived() && isUiEnded(it, anchorFor(it, today))
        }
        if (candidates.isEmpty()) return@withContext
        db.withTransaction {
            candidates.forEach { stale ->
                // 重新取实体：并发扫描/用户编辑可能已改变分类，避免用旧快照整条覆写
                val fresh = db.countdownDao().byId(stale.id) ?: return@forEach
                if (!fresh.isArchived()) {
                    db.countdownDao().update(fresh.copy(category = Archive.CATEGORY_NAME))
                }
            }
        }
        refreshWidgets()
        showToast("已自动归档 ${candidates.size} 个已结束倒数日")
    }

    fun unlock() { lockJob?.cancel(); _isLocked.value = false }
    fun lock() { _isLocked.value = true }

    /** 即将跳转系统界面（文件选择器 / 安装器），30 秒内不计为“离开应用” */
    fun suppressNextAutoLock() { suppressLockUntil = System.currentTimeMillis() + 30_000L }

    /** 回到前台：取消未到期的加锁，并清除系统界面抑制窗口 */
    fun onAppToForeground() {
        appInForeground = true
        lockJob?.cancel()
        suppressLockUntil = 0L
        // 只刷新内存时钟；重复日由引擎现算，禁止再写库滚动 targetDate
        val today = LocalDate.now()
        _today.value = today
        // 后台跨零点期间可能有条目变为结束态，回前台立即补扫一次
        viewModelScope.launch { autoArchiveEnded(today) }
    }

    /**
     * 应用退到后台：已开启应用锁则按用户设定的延时上锁。
     * 延时期间切回前台会取消计时；进程被杀则下次冷启动直接上锁。
     */
    fun onAppToBackground() {
        appInForeground = false
        viewModelScope.launch {
            // 必须读 DataStore 上游：settings 这个 StateFlow 有默认初值且WhileSubscribed，
            // 二级页面/长时间前台后可能拿到未同步的旧值，导致退后台不上锁。
            val s = settingsRepo.settings.first()
            if (!s.autoLockEnabled || s.lockPin.isBlank()) return@launch
            if (System.currentTimeMillis() < suppressLockUntil) {
                suppressLockUntil = 0L
                return@launch
            }
            lockJob?.cancel()
            val delayMs = s.lockDelaySec.coerceAtLeast(0) * 1000L
            if (delayMs <= 0) {
                if (!appInForeground) _isLocked.value = true
                return@launch
            }
            lockJob = launch {
                kotlinx.coroutines.delay(delayMs)
                if (!appInForeground) _isLocked.value = true
            }
        }
    }

    // ---- 隐私 ----
    fun togglePrivacy() = viewModelScope.launch { settingsRepo.setPrivacy(!settings.value.privacyOn) }
    fun mask(text: String): String = if (settings.value.privacyOn && text.isNotEmpty()) "••••" else text
    fun maskNumber(n: Int): String = if (settings.value.privacyOn) "••" else n.toString()

    // ---- 倒数日 ----

    /**
     * 对外唯一双锚点入口：UI / 提醒都调用它，避免各处自行 calcDays(targetDate)。
     * 带 date 参数的重载供显式收集了 vm.today 的页面传入当前时钟，确保跨零点重组后取到新值。
     */
    fun anchorFor(e: CountdownEntity): Anchor = RecurrenceEngine.anchorFor(e, today.value)
    fun anchorFor(e: CountdownEntity, date: LocalDate): Anchor = RecurrenceEngine.anchorFor(e, date)

    /**
     * 保存倒数日。targetDate 仍保存「首次发生日（公历）」，不再被自动滚动；
     * 农历的首次公历日由表单换算好后通过 date 传入，重复规则起点统一用 targetDate。
     */
    fun saveCountdown(
        id: String?, title: String, date: String, category: String, tone: String,
        includeStartDay: Boolean, remindDays: Int, note: String,
        calendarType: String = "solar", lunarYear: Int = 0, lunarMonth: Int = 0, lunarDay: Int = 0, lunarLeap: Boolean = false,
        repeatUnit: String = "NONE", repeatInterval: Int = 1,
        endType: String = "FOREVER", endCount: Int = 0, endDate: String = "", landing: String = "CLAMP",
        displayType: String = DEFAULT_DISPLAY_TYPE,
    ) = viewModelScope.launch {
        val now = System.currentTimeMillis()
        val existing = id?.let { db.countdownDao().byId(it) }
        val order = existing?.sortOrder ?: (db.countdownDao().all().first().maxOfOrNull { it.sortOrder }?.plus(1) ?: 0)
        // 间隔上限防御：每天重复最多 999 天，年/月重复最多 99，收敛旧数据/异常值
        val finalUnit = RecurrenceEngine.repeatUnitLiteral(repeatUnit)
        val finalInterval = repeatInterval.coerceIn(1, if (finalUnit == "DAY") 999 else 99)
        val item = CountdownEntity(
            id = id ?: UUID.randomUUID().toString(),
            title = title, targetDate = date, category = category, tone = tone,
            sortOrder = order, includeStartDay = includeStartDay, remindDays = remindDays,
            calendarType = RecurrenceEngine.normalizeCalendarType(calendarType),
            lunarYear = lunarYear, lunarMonth = lunarMonth, lunarDay = lunarDay, lunarLeap = lunarLeap,
            note = Crypto.encrypt(note, deviceKey),
            repeatUnit = finalUnit,
            repeatInterval = finalInterval,
            endType = RecurrenceEngine.endTypeLiteral(endType),
            endCount = if (RecurrenceEngine.endTypeLiteral(endType) == "COUNT") {
                endCount.coerceAtLeast(1)
            } else {
                endCount.coerceAtLeast(0)
            },
            endDate = endDate,
            landing = RecurrenceEngine.landingLiteral(landing),
            displayType = displayTypeLiteral(displayType),
        )
        if (id == null) db.countdownDao().insert(item) else db.countdownDao().update(item)
        refreshWidgets()
        showToast("已保存")
    }

    fun deleteCountdown(item: CountdownEntity) = viewModelScope.launch {
        db.countdownDao().delete(item)
        refreshWidgets()
        showToast("已删除")
    }

    /** 倒数日数据变更后刷新所有桌面卡片实例 */
    private suspend fun refreshWidgets() {
        try {
            com.dailyrecord.app.ui.CountdownWidget().updateAll(getApplication())
        } catch (e: Exception) {
            // 桌面卡片刷新失败不影响主流程
        }
    }

    /** 拖动排序：传入新的 id 顺序，批量写入 sortOrder */
    fun reorderCountdowns(orderedIds: List<String>) = viewModelScope.launch {
        // 直接读数据库真实列表，且只改 sortOrder 一列：
        // 之前用 StateFlow 缓存的实体整条覆写，Flow 尚未同步时会把旧字段写回去或漏掉新条目，
        // 表现为相邻两条拖动后顺序没保存。
        db.withTransaction {
            val all = db.countdownDao().all().first()
            val rank = orderedIds.withIndex().associate { it.value to it.index }
            all.forEach { item ->
                // 不在 orderedIds 中的项（典型是归档项）保持原 sortOrder，
                // 否则归档后拖排会把它们挤到末尾，恢复归档时顺序丢失。
                val order = rank[item.id] ?: return@forEach
                db.countdownDao().updateSortOrder(item.id, order)
            }
        }
    }

    fun decryptNote(cipher: String): String = Crypto.decrypt(cipher, deviceKey)

    // ---- 日记记录 ----
    fun saveRecord(id: String?, date: String, time: String, title: String, durationMin: Int, mood: String, method: String, tags: String, note: String) = viewModelScope.launch {
        val now = System.currentTimeMillis()
        // 编辑旧记录时保留 createdAt，否则同日期记录会因创建时间被改写而莫名换序
        val existing = id?.let { db.recordDao().byId(it) }
        val item = RecordEntity(
            id = id ?: UUID.randomUUID().toString(),
            date = date, time = time, title = title, durationMin = durationMin, mood = mood,
            method = method, tags = tags, note = Crypto.encrypt(note, deviceKey),
            createdAt = existing?.createdAt ?: now,
        )
        if (id == null) db.recordDao().insert(item) else db.recordDao().update(item)
        showToast("已保存")
    }

    fun deleteRecord(item: RecordEntity) = viewModelScope.launch {
        db.recordDao().delete(item); showToast("已删除")
    }

    // ---- 月经记录 ----
    /** 保存月经段：endDate 空串 = 进行中；备注复用 Crypto 加密；编辑保留 createdAt */
    fun savePeriod(id: String?, startDate: String, endDate: String, flow: String, note: String, dailyFlows: String = "") = viewModelScope.launch {
        val existing = id?.let { db.periodDao().byId(it) }
        val item = PeriodEntity(
            id = id ?: UUID.randomUUID().toString(),
            startDate = startDate,
            endDate = endDate,
            flow = flow,
            note = Crypto.encrypt(note, deviceKey),
            createdAt = existing?.createdAt ?: System.currentTimeMillis(),
            dailyFlows = dailyFlows,
        )
        if (id == null) db.periodDao().insert(item) else db.periodDao().update(item)
        showToast("已保存")
    }

    fun deletePeriod(item: PeriodEntity) = viewModelScope.launch {
        db.periodDao().delete(item); showToast("已删除")
    }

    fun decryptPeriodNote(cipher: String): String = Crypto.decrypt(cipher, deviceKey)

    // ---- 标签 ----

    /**
     * 新增标签：同名校验（trim 后精确比较）与插入放在同一 Room 事务内，
     * 使 check-then-write 原子化——并发双击时后到的事务会看到先到者已插入的数据，无法绕过查重。
     * 与 addCategory 保持同一套回调方案：调用方只在成功时关闭新建弹窗。
     */
    fun addTag(
        name: String, color: String,
        onResult: (Boolean) -> Unit = {},
    ) = viewModelScope.launch {
        val newName = name.trim()
        var ok = true
        db.withTransaction {
            // 直接查库，避免 StateFlow 尚未同步时漏判同名；判重与插入同事务
            if (db.tagDao().all().first().any { it.name.trim() == newName }) {
                ok = false
                return@withTransaction
            }
            val now = System.currentTimeMillis()
            db.tagDao().insert(TagEntity(UUID.randomUUID().toString(), newName, color, now))
        }
        // toast / 回调留在事务外，避免 UI 副作用混入事务
        if (!ok) {
            showToast("已存在同名标签")
            onResult(false)
            return@launch
        }
        showToast("标签已添加")
        onResult(true)
    }

    /**
     * 编辑已有标签：更新名称/颜色，保留 id 与 createdAt（排序不跳动）。
     * 改名时的同名校验（排除自身 id）、引用记录同步与实体更新全部放在同一事务内，
     * 与 updateCategory 一致：失败时不写库、不改引用记录，并回调 onResult(false)。
     */
    fun updateTag(
        item: TagEntity, name: String, color: String,
        onResult: (Boolean) -> Unit = {},
    ) = viewModelScope.launch {
        val newName = name.trim()
        val renamed = newName != item.name
        var ok = true
        db.withTransaction {
            // 直接查库校验同名，排除自身 id（StateFlow 可能尚未同步）；判重与更新同事务
            if (db.tagDao().all().first().any { it.id != item.id && it.name.trim() == newName }) {
                ok = false
                return@withTransaction
            }
            if (renamed) {
                // 直接查库；把记录 tags 中的旧标签名逐个替换为新名，保留其他历史标签
                db.recordDao().all().first().filter { r -> r.tags.split(",").any { it.trim() == item.name } }.forEach { r ->
                    val updated = r.tags.split(",").map { it.trim() }.filter { it.isNotEmpty() }
                        .joinToString(",") { if (it == item.name) newName else it }
                    db.recordDao().update(r.copy(tags = updated))
                }
            }
            db.tagDao().update(item.copy(name = newName, color = color))
        }
        // toast / 回调留在事务外，避免 UI 副作用混入事务
        if (!ok) {
            showToast("已存在同名标签")
            onResult(false)
            return@launch
        }
        showToast("标签已更新")
        onResult(true)
    }

    // ---- 倒数日分类 ----

    /**
     * 新增分类：同名校验（trim 后精确比较，中文名直接 equals）与插入放在同一 Room 事务内，
     * 使 check-then-write 原子化——并发双击时后到的事务会看到先到者已插入的数据，无法绕过查重。
     * 结果通过 onResult 在 viewModelScope（Main）上回调：调用方只在成功时选中新分类/关闭弹窗，
     * 避免异步查重失败时表单误选中一个并不存在的分类名。
     */
    fun addCategory(
        name: String, icon: String, color: String,
        onResult: (Boolean) -> Unit = {},
    ) = viewModelScope.launch {
        val newName = name.trim()
        if (newName == Archive.CATEGORY_NAME) {
            showToast("「归档」为系统分类，不能新建")
            onResult(false)
            return@launch
        }
        var ok = true
        db.withTransaction {
            // 直接查库，避免 StateFlow 尚未同步时漏判同名；判重与插入同事务，避免并发双击写入重复分类
            if (db.categoryDao().all().first().any { it.name.trim() == newName }) {
                ok = false
                return@withTransaction
            }
            val now = System.currentTimeMillis()
            db.categoryDao().insert(CategoryEntity(java.util.UUID.randomUUID().toString(), newName, icon, color, now))
        }
        // toast / 回调留在事务外，避免 UI 副作用混入事务
        if (!ok) {
            showToast("已存在同名分类")
            onResult(false)
            return@launch
        }
        showToast("分类已添加")
        onResult(true)
    }

    /**
     * 编辑已有分类：更新名称/图标/颜色，保留 id 与 createdAt（排序不跳动）。
     * 改名时的同名校验（排除自身 id）与写库放在同一事务内，check-then-write 原子化，
     * 并发改名不会双双通过校验；重复时不写库、不改引用记录，并回调 onResult(false)。
     * 校验通过后在事务内同步把引用旧名称的倒数日记录改为新名称，避免记录指向已不存在的分类名。
     */
    fun updateCategory(
        item: CategoryEntity, name: String, icon: String, color: String,
        onResult: (Boolean) -> Unit = {},
    ) = viewModelScope.launch {
        if (item.isArchiveCategory()) {
            showToast("归档分类不可编辑")
            onResult(false)
            return@launch
        }
        val newName = name.trim()
        if (newName == Archive.CATEGORY_NAME) {
            showToast("「归档」为系统分类，不能作为分类名")
            onResult(false)
            return@launch
        }
        val renamed = newName != item.name
        var ok = true
        db.withTransaction {
            // 直接查库校验同名，排除自身 id（StateFlow 可能尚未同步）；判重与更新同事务
            if (db.categoryDao().all().first().any { it.id != item.id && it.name.trim() == newName }) {
                ok = false
                return@withTransaction
            }
            if (renamed) {
                // 直接查库，避免 StateFlow 尚未同步时漏改记录
                db.countdownDao().all().first().filter { it.category == item.name }.forEach { c ->
                    db.countdownDao().update(c.copy(category = newName))
                }
            }
            db.categoryDao().update(item.copy(name = newName, icon = icon, color = color))
        }
        // toast / 回调留在事务外，避免 UI 副作用混入事务
        if (!ok) {
            showToast("已存在同名分类")
            onResult(false)
            return@launch
        }
        showToast("分类已更新")
        onResult(true)
    }

    fun deleteCategory(item: CategoryEntity) = viewModelScope.launch {
        if (item.isArchiveCategory()) {
            showToast("归档分类不可删除")
            return@launch
        }
        db.categoryDao().delete(item)
    }

    /** 删除分类：倒数日记录保留，只把它们的分类置空（事务内查库快照，避免半状态） */
    fun removeCategory(item: CategoryEntity) = viewModelScope.launch {
        if (item.isArchiveCategory()) {
            showToast("归档分类不可删除")
            return@launch
        }
        db.withTransaction {
            // 直接查库，避免 StateFlow 尚未同步时漏改记录（与 updateCategory 一致）
            db.countdownDao().all().first().filter { it.category == item.name }.forEach { c ->
                db.countdownDao().update(c.copy(category = ""))
            }
            db.categoryDao().delete(item)
        }
        showToast("已删除分类「${item.name}」，相关记录已保留")
    }

    /**
     * 分类拖动排序：按传入的 id 顺序重写 createdAt（Dao 以 createdAt ASC 排序）。
     * 不加字段、不做迁移——createdAt 本就是分类的稳定排序键，重写它即可让
     * 倒数日页筛选栏、新建/编辑页分类 chips 三处显示顺序一起联动（共用 categories StateFlow）。
     * 基准取当前最小 createdAt，整体平移到连续区间；归档是系统分类恒在末位，绝不被拖到中间。
     */
    fun reorderCategories(orderedIds: List<String>) = viewModelScope.launch(Dispatchers.IO) {
        db.withTransaction {
            val all = db.categoryDao().all().first()
            val byId = all.associateBy { it.id }
            // 归档不参与拖动：从传入序列里剔除，固定追加到末尾
            val regularIds = orderedIds.filter { id -> byId[id]?.isArchiveCategory() != true }
            val archiveIds = all.filter { it.isArchiveCategory() }.map { it.id }
            val finalOrder = regularIds + archiveIds
            // 用当前最小 createdAt 作为基准，保证新序号不与既有分类交叉
            val base = all.minOfOrNull { it.createdAt } ?: 0L
            finalOrder.forEachIndexed { index, id ->
                val cat = byId[id] ?: return@forEachIndexed
                db.categoryDao().update(cat.copy(createdAt = base + index))
            }
        }
    }

    /**
     * 标签拖动排序：按传入的 id 顺序重写 createdAt（Dao 以 createdAt ASC 排序）。
     * 不加字段、不做迁移——createdAt 本就是标签的稳定排序键，重写它即可让
     * 记录表单、管理页等所有消费 tags StateFlow 的地方一起联动（共用 tags StateFlow）。
     * 基准取当前最小 createdAt，整体平移到连续区间；写法与 reorderCategories 保持一致。
     */
    fun reorderTags(orderedIds: List<String>) = viewModelScope.launch(Dispatchers.IO) {
        db.withTransaction {
            val all = db.tagDao().all().first()
            val byId = all.associateBy { it.id }
            // 用当前最小 createdAt 作为基准，保证新序号不与既有标签交叉
            val base = all.minOfOrNull { it.createdAt } ?: 0L
            orderedIds.forEachIndexed { index, id ->
                val tag = byId[id] ?: return@forEachIndexed
                db.tagDao().update(tag.copy(createdAt = base + index))
            }
        }
    }

    /** 删除标签：记录保留，只从记录的标签列表里移除该标签（事务内查库快照，避免半状态） */
    fun removeTagAndCleanRecords(item: TagEntity) = viewModelScope.launch {
        db.withTransaction {
            // 直接查库，避免 StateFlow 尚未同步时漏改记录（与 removeCategory 一致）
            db.recordDao().all().first().filter { r -> r.tags.split(",").any { it.trim() == item.name } }.forEach { r ->
                val left = r.tags.split(",").map { it.trim() }.filter { it.isNotEmpty() && it != item.name }.joinToString(",")
                db.recordDao().update(r.copy(tags = left))
            }
            db.tagDao().delete(item)
        }
        showToast("已删除标签「${item.name}」，相关记录已保留")
    }

    // ---- 数据管理 ----
    fun clearAllData() = viewModelScope.launch {
        db.countdownDao().clear()
        db.recordDao().clear()
        db.tagDao().clear()
        db.categoryDao().clear()
        db.periodDao().clear()
        settingsRepo.resetSeeded()
        // 自愈：清空后立即补回归档分类，不必等下次冷启动
        ensureArchiveCategory()
        refreshWidgets()
        showToast("已清空所有数据")
    }

    /** 组装 JSON 备份文本（明文，含解密后的备注与完整元数据） */
    suspend fun buildJson(): String = withContext(Dispatchers.IO) {
        // 必须直接查库：tags/categories 的 StateFlow 是 WhileSubscribed，
        // 导出页未收集它们时 .value 是空列表，会导致标签/分类导出为空。
        val c = db.countdownDao().all().first()
        val r = db.recordDao().all().first()
        val tg = db.tagDao().all().first()
        val cats = db.categoryDao().all().first()
        // 月经数据默认纳入备份，无需用户额外选择
        val pr = db.periodDao().all().first()
        val sb = StringBuilder()
        sb.append("{\n  \"app\": \"日常记录\", \"version\": \"").append(LOCAL_VERSION).append("\", \"exportedAt\": ")
        sb.append(System.currentTimeMillis()).append(",\n  \"countdowns\": [\n")
        c.forEachIndexed { i, x ->
            sb.append("    {\"title\": \"${esc(x.title)}\", \"date\": \"${x.targetDate}\", \"category\": \"${esc(x.category)}\"")
            sb.append(", \"note\": \"${esc(decryptNote(x.note))}\"")
            sb.append(", \"calendarType\": \"${x.calendarType}\", \"lunarYear\": ${x.lunarYear}, \"lunarMonth\": ${x.lunarMonth}")
            sb.append(", \"lunarDay\": ${x.lunarDay}, \"lunarLeap\": ${x.lunarLeap}")
            sb.append(", \"includeStartDay\": ${x.includeStartDay}, \"remindDays\": ${x.remindDays}")
            // 已精简（导入端忽略的字段不再导出）：tone（导入写死 accent）、sortOrder（导入重新编号）、
            // originDate（起点恒等于 targetDate）。旧备份带这些 key 时导入端依然忽略，兼容不受影响。
            sb.append(", \"repeatUnit\": \"${esc(x.repeatUnit)}\"")
            sb.append(", \"repeatInterval\": ${x.repeatInterval}, \"endType\": \"${esc(x.endType)}\"")
            sb.append(", \"endCount\": ${x.endCount}, \"endDate\": \"${esc(x.endDate)}\"")
            sb.append(", \"landing\": \"${esc(x.landing)}\"")
            sb.append(", \"displayType\": \"${esc(displayTypeLiteral(x.displayType))}\"}")
            if (i < c.size - 1) sb.append(",")
            sb.append("\n")
        }
        sb.append("  ],\n  \"records\": [\n")
        r.forEachIndexed { i, x ->
            sb.append("    {\"date\": \"${x.date}\", \"time\": \"${x.time}\", \"title\": \"${esc(x.title)}\", \"durationMin\": ${x.durationMin}")
            sb.append(", \"mood\": \"${esc(x.mood)}\", \"method\": \"${esc(x.method)}\", \"tags\": \"${esc(x.tags)}\"")
            sb.append(", \"note\": \"${esc(decryptNote(x.note))}\"}")
            if (i < r.size - 1) sb.append(",")
            sb.append("\n")
        }
        sb.append("  ],\n  \"tags\": [\n")
        tg.forEachIndexed { i, x ->
            sb.append("    {\"name\": \"${esc(x.name)}\", \"color\": \"${x.color}\"}")
            if (i < tg.size - 1) sb.append(",")
            sb.append("\n")
        }
        sb.append("  ],\n  \"categories\": [\n")
        cats.forEachIndexed { i, x ->
            sb.append("    {\"name\": \"${esc(x.name)}\", \"icon\": \"${esc(x.icon)}\", \"color\": \"${x.color}\"}")
            if (i < cats.size - 1) sb.append(",")
            sb.append("\n")
        }
        sb.append("  ],\n  \"periods\": [\n")
        pr.forEachIndexed { i, x ->
            sb.append("    {\"startDate\": \"${x.startDate}\", \"endDate\": \"${x.endDate}\", \"flow\": \"${esc(x.flow)}\"")
            sb.append(", \"note\": \"${esc(decryptNote(x.note))}\"")
            sb.append(", \"dailyFlows\": \"${esc(x.dailyFlows)}\"}")
            if (i < pr.size - 1) sb.append(",")
            sb.append("\n")
        }
        sb.append("  ]\n}")
        sb.toString()
    }

    /** 组装 Excel 工作簿（4 个工作表：倒数日 / 记录 / 标签 / 分类） */
    suspend fun buildExcel(): ByteArray = withContext(Dispatchers.IO) {
        // 同样直接查库，避免 WhileSubscribed 的 StateFlow 在导出页未收集时为空
        val c = db.countdownDao().all().first().sortedBy { it.sortOrder }
        val r = db.recordDao().all().first().sortedWith(compareByDescending<RecordEntity> { it.date }.thenByDescending { it.time })
        val tg = db.tagDao().all().first()
        val cats = db.categoryDao().all().first()
        // 月经数据默认纳入备份，无需用户额外选择
        val pr = db.periodDao().all().first().sortedBy { it.startDate }

        val countdownSheet = XlsxSheet(
            name = "倒数日",
            // 表头 15 列（最精简）：去掉可实时推导/冗余的「农历日期」「状态」「首次日期」。
            // 「历法 + 农历源数据」可完整恢复农历；状态可实时算；首次日期恒等于目标日期。
            // 导入端按此固定列位读取（不兼容旧版本），改动表头顺序时须同步 parseImportTables。
            header = listOf(
                "标题", "目标日期", "历法", "分类", "提前提醒", "备注", "农历源数据", "包含起始日",
                "重复单位", "间隔N", "终止方式", "终止次数", "终止日期", "落点策略", "展示类型",
            ),
            widths = listOf(26, 15, 9, 12, 11, 40, 20, 12, 11, 9, 13, 11, 15, 11, 14),
            rows = c.map { x ->
                // 农历只需导出源数据（导入端据此恢复），中文农历日期已精简
                val validLunar = x.calendarType == "lunar" && x.lunarYear > 0 && x.lunarMonth in 1..12 && x.lunarDay in 1..30
                val lunarRaw = if (validLunar) "${x.lunarYear},${x.lunarMonth},${x.lunarDay},${x.lunarLeap}" else ""
                listOf<Any?>(
                    x.title,
                    x.targetDate,
                    if (x.calendarType == "lunar") "农历" else "公历",
                    x.category,
                    if (x.remindDays > 0) "提前 ${x.remindDays} 天" else "不提醒",
                    decryptNote(x.note),
                    lunarRaw,
                    if (x.includeStartDay) "是" else "否",
                    x.repeatUnit,
                    x.repeatInterval,
                    x.endType,
                    x.endCount,
                    x.endDate,
                    x.landing,
                    displayTypeLiteral(x.displayType),
                )
            },
        )

        val recordSheet = XlsxSheet(
            name = "亲密记录",
            header = listOf("日期", "时间", "标题", "时长(分钟)", "心情", "方式", "标签", "备注"),
            widths = listOf(14, 10, 26, 12, 10, 28, 20, 40),
            rows = r.map { x ->
                listOf<Any?>(
                    x.date, x.time, x.title, x.durationMin, x.mood, x.method, x.tags, decryptNote(x.note),
                )
            },
        )

        val tagSheet = XlsxSheet(
            name = "标签",
            header = listOf("标签名称", "颜色"),
            widths = listOf(24, 14),
            rows = tg.map { listOf<Any?>(it.name, it.color) },
        )

        val categorySheet = XlsxSheet(
            name = "分类",
            header = listOf("分类名称", "图标", "颜色"),
            widths = listOf(24, 14, 14),
            rows = cats.map { listOf<Any?>(it.name, it.icon, it.color) },
        )

        val periodSheet = XlsxSheet(
            name = "月经",
            header = listOf("开始日期", "结束日期", "量", "备注", "逐日经量"),
            widths = listOf(14, 14, 8, 40, 40),
            rows = pr.map { x ->
                listOf<Any?>(x.startDate, x.endDate, x.flow, decryptNote(x.note), x.dailyFlows)
            },
        )

        val sheets = listOf(countdownSheet, recordSheet, tagSheet, categorySheet, periodSheet)
        XlsxWriter.build(sheets)
    }

    /** 导出文件名：日常记录-20261121-1106.xlsx */
    fun exportFileName(ext: String): String {
        val now = java.time.LocalDateTime.now()
        val stamp = String.format("%04d%02d%02d-%02d%02d", now.year, now.monthValue, now.dayOfMonth, now.hour, now.minute)
        return "日常记录-$stamp.$ext"
    }

    // ---- 数据导入 ----

    /** 解析选择的文件（xlsx 或 json），只产出预览数据，不写库 */
    suspend fun prepareImport(bytes: ByteArray, mime: String): ImportPayload = withContext(Dispatchers.IO) {
        if (bytes.isEmpty()) throw IllegalArgumentException("文件为空")
        val text = String(bytes, Charsets.UTF_8)
        // 直接用数据库真实最大 sortOrder 分配导入项序号，避免 StateFlow 未同步导致序号冲突
        val nextOrder = db.countdownDao().all().first().maxOfOrNull { it.sortOrder }?.plus(1) ?: 0
        if (mime.contains("json", ignoreCase = true) || text.trimStart().startsWith("{")) {
            parseJsonImport(text, nextOrder)
        } else {
            parseImportTables(com.dailyrecord.app.util.XlsxReader.read(bytes), nextOrder)
        }
    }

    /** 确认后追加写入数据库（不覆盖已有数据） */
    suspend fun commitImport(payload: ImportPayload) = withContext(Dispatchers.IO) {
        payload.countdowns.forEach { db.countdownDao().insert(it) }
        payload.records.forEach { db.recordDao().insert(it) }
        payload.tags.forEach { db.tagDao().insert(it) }
        payload.periods.forEach { db.periodDao().insert(it) }
        // 归档分类统一由代码播种，禁止导入产生第二个同名归档分类；倒数日数据照常导入
        payload.categories.filterNot { it.name.trim() == Archive.CATEGORY_NAME }
            .forEach { db.categoryDao().insert(it) }
        // 导入的结束态条目立即归档，不必等下次冷启动/跨零点扫描
        autoArchiveEnded(LocalDate.now())
        refreshWidgets()
    }

    /** JSON 备份直接解析为实体（不兼容旧版本，字段与 buildJson 一一对应） */
    private fun parseJsonImport(text: String, nextOrder: Int): ImportPayload {
        val j = org.json.JSONObject(text)
        val now = System.currentTimeMillis()
        val key = deviceKey
        var order = nextOrder

        val countdowns = mutableListOf<CountdownEntity>()
        j.optJSONArray("countdowns")?.let { arr ->
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val title = o.optString("title")
                val date = parseImportedDate(o.optString("date")) ?: continue
                countdowns.add(
                    CountdownEntity(
                        id = java.util.UUID.randomUUID().toString(),
                        title = title,
                        targetDate = date.toString(),
                        category = o.optString("category").ifBlank { "生活" },
                        tone = "accent",
                        sortOrder = order++,
                        includeStartDay = o.optBoolean("includeStartDay"),
                        remindDays = o.optInt("remindDays", 0),
                        calendarType = if (o.optString("calendarType") == "lunar") "lunar" else "solar",
                        lunarYear = o.optInt("lunarYear", 0),
                        lunarMonth = o.optInt("lunarMonth", 0),
                        lunarDay = o.optInt("lunarDay", 0),
                        lunarLeap = o.optBoolean("lunarLeap"),
                        note = Crypto.encrypt(o.optString("note"), key),
                        repeatUnit = o.optString("repeatUnit").ifBlank { "NONE" },
                        repeatInterval = o.optInt("repeatInterval", 1).coerceAtLeast(1),
                        endType = o.optString("endType").ifBlank { "FOREVER" },
                        endCount = o.optInt("endCount", 0),
                        endDate = o.optString("endDate"),
                        landing = o.optString("landing").ifBlank { "CLAMP" },
                        displayType = com.dailyrecord.app.data.displayTypeLiteral(o.optString("displayType")),
                    )
                )
            }
        }

        val records = mutableListOf<RecordEntity>()
        j.optJSONArray("records")?.let { arr ->
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val date = parseImportedDate(o.optString("date")) ?: continue
                records.add(
                    RecordEntity(
                        id = java.util.UUID.randomUUID().toString(),
                        date = date.toString(),
                        time = o.optString("time").ifBlank { "12:00" },
                        title = o.optString("title").ifBlank { "导入的记录" },
                        durationMin = o.optInt("durationMin", 0),
                        mood = o.optString("mood").ifBlank { "开心" },
                        method = o.optString("method"),
                        tags = o.optString("tags"),
                        note = Crypto.encrypt(o.optString("note"), key),
                        createdAt = now,
                    )
                )
            }
        }

        val tags = mutableListOf<TagEntity>()
        j.optJSONArray("tags")?.let { arr ->
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val name = o.optString("name")
                if (name.isBlank()) continue
                val color = o.optString("color").ifBlank { "#4F6BED" }
                tags.add(TagEntity(java.util.UUID.randomUUID().toString(), name, color, now))
            }
        }

        val categories = mutableListOf<CategoryEntity>()
        j.optJSONArray("categories")?.let { arr ->
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val name = o.optString("name")
                if (name.isBlank()) continue
                val color = o.optString("color").ifBlank { "#4F6BED" }
                categories.add(
                    CategoryEntity(
                        id = java.util.UUID.randomUUID().toString(),
                        name = name,
                        icon = o.optString("icon").ifBlank { "🏠" },
                        color = color,
                        createdAt = now,
                    )
                )
            }
        }

        val periods = mutableListOf<PeriodEntity>()
        j.optJSONArray("periods")?.let { arr ->
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val start = parseImportedDate(o.optString("startDate")) ?: continue
                val endRaw = o.optString("endDate")
                val end = if (endRaw.isBlank()) "" else (parseImportedDate(endRaw)?.toString() ?: "")
                periods.add(
                    PeriodEntity(
                        id = java.util.UUID.randomUUID().toString(),
                        startDate = start.toString(),
                        endDate = end,
                        flow = o.optString("flow").ifBlank { "中" },
                        note = Crypto.encrypt(o.optString("note"), key),
                        createdAt = now,
                        dailyFlows = o.optString("dailyFlows"),
                    )
                )
            }
        }

        return ImportPayload(countdowns, records, tags, categories, periods)
    }

    /**
     * Excel 备份直接解析为实体（不兼容旧版本）。
     * 表头与 buildExcel 严格一致：倒数日 15 列 / 亲密记录 8 列 / 标签 2 列 / 分类 3 列；
     * 数据行从第 2 行开始（第 1 行是表头），按固定列位读取。
     */
    private fun parseImportTables(tables: List<com.dailyrecord.app.util.XlsxReader.Table>, nextOrderStart: Int): ImportPayload {
        fun table(name: String) = tables.firstOrNull { it.name == name }
        fun dataRows(t: com.dailyrecord.app.util.XlsxReader.Table?) = t?.rows?.orEmpty()?.drop(1) ?: emptyList()
        fun cell(row: List<String>, i: Int) = row.getOrNull(i)?.trim() ?: ""
        val now = System.currentTimeMillis()
        val key = deviceKey
        var order = nextOrderStart

        // ---- 倒数日：标题/目标日期/历法/分类/提前提醒/备注/农历源数据/包含起始日/重复单位/间隔N/终止方式/终止次数/终止日期/落点策略/展示类型 ----
        val countdowns = mutableListOf<CountdownEntity>()
        dataRows(table("倒数日")).forEach { row ->
            val title = cell(row, 0).ifBlank { return@forEach }
            val date = parseImportedDate(cell(row, 1)) ?: return@forEach
            val isLunar = cell(row, 2) == "农历"
            val parts = cell(row, 6).split(",") // 农历源数据 yyyy,m,d,leap
            val ly = if (isLunar && parts.size >= 4) parts[0].toIntOrNull() ?: 0 else 0
            val lm = if (isLunar && parts.size >= 4) parts[1].toIntOrNull() ?: 0 else 0
            val ld = if (isLunar && parts.size >= 4) parts[2].toIntOrNull() ?: 0 else 0
            val lleap = isLunar && parts.size >= 4 && parts[3].toBooleanStrictOrNull() == true
            countdowns.add(
                CountdownEntity(
                    id = java.util.UUID.randomUUID().toString(),
                    title = title,
                    targetDate = date.toString(),
                    category = cell(row, 3).ifBlank { "生活" },
                    tone = "accent",
                    sortOrder = order++,
                    includeStartDay = cell(row, 7) == "是",
                    remindDays = Regex("""\d+""").find(cell(row, 4))?.value?.toIntOrNull() ?: 0,
                    calendarType = if (isLunar) "lunar" else "solar",
                    lunarYear = ly, lunarMonth = lm, lunarDay = ld, lunarLeap = lleap,
                    note = Crypto.encrypt(cell(row, 5), key),
                    repeatUnit = cell(row, 8).ifBlank { "NONE" },
                    repeatInterval = cell(row, 9).toIntOrNull()?.coerceAtLeast(1) ?: 1,
                    endType = cell(row, 10).ifBlank { "FOREVER" },
                    endCount = cell(row, 11).toIntOrNull()?.coerceAtLeast(0) ?: 0,
                    endDate = cell(row, 12),
                    landing = cell(row, 13).ifBlank { "CLAMP" },
                    displayType = displayTypeLiteral(cell(row, 14)),
                )
            )
        }

        // ---- 亲密记录：日期/时间/标题/时长/心情/方式/标签/备注 ----
        val records = mutableListOf<RecordEntity>()
        dataRows(table("亲密记录")).forEach { row ->
            val date = parseImportedDate(cell(row, 0)) ?: return@forEach
            records.add(
                RecordEntity(
                    id = java.util.UUID.randomUUID().toString(),
                    date = date.toString(),
                    time = cell(row, 1).ifBlank { "12:00" },
                    title = cell(row, 2).ifBlank { "导入的记录" },
                    durationMin = cell(row, 3).toIntOrNull()?.coerceAtLeast(0) ?: 0,
                    mood = cell(row, 4).ifBlank { "开心" },
                    method = cell(row, 5),
                    tags = cell(row, 6),
                    note = Crypto.encrypt(cell(row, 7), key),
                    createdAt = now,
                )
            )
        }

        // ---- 标签：标签名称/颜色 ----
        val tags = mutableListOf<TagEntity>()
        dataRows(table("标签")).forEach { row ->
            val name = cell(row, 0).ifBlank { return@forEach }
            tags.add(TagEntity(java.util.UUID.randomUUID().toString(), name, cell(row, 1).ifBlank { "#4F6BED" }, now))
        }

        // ---- 分类：分类名称/图标/颜色 ----
        val categories = mutableListOf<CategoryEntity>()
        dataRows(table("分类")).forEach { row ->
            val name = cell(row, 0).ifBlank { return@forEach }
            categories.add(
                CategoryEntity(
                    id = java.util.UUID.randomUUID().toString(),
                    name = name,
                    icon = cell(row, 1).ifBlank { "🏠" },
                    color = cell(row, 2).ifBlank { "#4F6BED" },
                    createdAt = now,
                )
            )
        }

        // ---- 月经：开始日期/结束日期/量/备注 ----
        val periods = mutableListOf<PeriodEntity>()
        dataRows(table("月经")).forEach { row ->
            val start = parseImportedDate(cell(row, 0)) ?: return@forEach
            val endRaw = cell(row, 1)
            val end = if (endRaw.isBlank()) "" else (parseImportedDate(endRaw)?.toString() ?: "")
            periods.add(
                PeriodEntity(
                    id = java.util.UUID.randomUUID().toString(),
                    startDate = start.toString(),
                    endDate = end,
                    flow = cell(row, 2).ifBlank { "中" },
                    note = Crypto.encrypt(cell(row, 3), key),
                    createdAt = now,
                    dailyFlows = cell(row, 4),
                )
            )
        }

        return ImportPayload(countdowns, records, tags, categories, periods)
    }

    /** 兼容 Excel/WPS 的日期类型（底层为数字序列号，基准 1899-12-30）与常见文本日期 */
    private fun parseImportedDate(raw: String): java.time.LocalDate? {
        val s = raw.trim()
        if (s.isBlank()) return null
        val serial = s.toDoubleOrNull()
        if (serial != null && serial in 1.0..80000.0) {
            return try {
                java.time.LocalDate.of(1899, 12, 30).plusDays(serial.toLong())
            } catch (e: Exception) { null }
        }
        return com.dailyrecord.app.util.parseDateLoose(s)
    }

    /** JSON 字符串转义：覆盖全部控制字符，避免从别处粘贴的 \r / \t 让备份文件损坏 */
    private fun esc(s: String): String {
        val sb = StringBuilder(s.length + 8)
        s.forEach { ch ->
            when (ch) {
                '\\' -> sb.append("\\\\")
                '"' -> sb.append("\\\"")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                '\b' -> sb.append("\\b")
                '\u000C' -> sb.append("\\f")
                else -> if (ch.code >= 0x20) sb.append(ch)
            }
        }
        return sb.toString()
    }

    // ---- 设置 ----
    fun setTheme(mode: String) = viewModelScope.launch { settingsRepo.setTheme(mode) }
    fun setAccent(c: String) = viewModelScope.launch { settingsRepo.setAccent(c) }
    fun setMaterial(material: String) = viewModelScope.launch { settingsRepo.setMaterial(material) }
    fun setAutoLock(on: Boolean) = viewModelScope.launch {
        settingsRepo.setAutoLock(on)
        if (!on) _isLocked.value = false
    }
    fun setPin(pin: String) = viewModelScope.launch { settingsRepo.setPin(pin) }
    fun setLockMethod(method: String) = viewModelScope.launch { settingsRepo.setLockMethod(method) }
    fun setLockDelay(sec: Int) = viewModelScope.launch { settingsRepo.setLockDelay(sec) }
    fun setAutoHideNav(on: Boolean) = viewModelScope.launch { settingsRepo.setAutoHideNav(on) }
    fun canUseBiometric(): Boolean = com.dailyrecord.app.util.BiometricAuth.available(getApplication())

    // ---- 在线升级 ----
    fun checkUpdate(manual: Boolean = false) = viewModelScope.launch {
        val result = updateManager.check()
        _update.value = result
        if (result.hasUpdate) {
            _updateSheet.value = true
            settingsRepo.setLastCheck(System.currentTimeMillis())
        } else if (manual) {
            showToast("已是最新版本")
        }
    }
    fun dismissUpdateSheet() {
        _updateSheet.value = false
        downloadJob?.cancel()
        downloadJob = null
        if (activeDownloadId > 0) updateManager.cancelDownload(activeDownloadId)
        activeDownloadId = -1L
        _updateProgress.value = -1
    }
    fun startUpdate(info: VersionInfo) {
        if (!updateManager.canInstallUnknownApps()) {
            showToast("请先允许安装未知应用")
            try {
                val i = android.content.Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES)
                i.data = android.net.Uri.parse("package:${getApplication<Application>().packageName}")
                i.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                suppressNextAutoLock()
                getApplication<Application>().startActivity(i)
            } catch (e: Exception) {}
            return
        }
        // 用独立的任务状态防重入，不再依赖显示用的 progress（弹窗关闭会把 progress 置 -1）
        if (downloadJob?.isActive == true) return
        _updateProgress.value = 0
        val downloadId = updateManager.downloadAndInstall(info)
        if (downloadId < 0) {
            showToast("下载启动失败，请重试")
            _updateProgress.value = -1
            return
        }
        activeDownloadId = downloadId
        // 不能直接显示 DownloadManager 的百分比：12MB 包在 WiFi 下常常 1 秒内完成，
        // 120ms 轮询采不到中间值，用户只会看到 0 → 100。
        // 方案：真实进度与一条随时间上升的「渐进基线」取较大值，再平滑爬升；
        // 下载完成后仍要把可见进度走到 100，保证整个过程肉眼连续可见。
        downloadJob = viewModelScope.launch {
            try {
            val startedAt = System.currentTimeMillis()
            var lastQueryAt = 0L
            var actual = 0
            var shown = 0f
            val maxDuration = 5 * 60 * 1000L

            while (true) {
                kotlinx.coroutines.delay(60)
                val now = System.currentTimeMillis()
                val elapsed = now - startedAt

                // 真实进度每 150ms 查一次即可，避免高频 IPC
                if (now - lastQueryAt >= 150L) {
                    actual = updateManager.queryProgress(downloadId)
                    lastQueryAt = now
                }
                if (actual == -1) {
                    showToast("下载失败，请重试")
                    _updateProgress.value = -1
                    return@launch
                }
                if (elapsed > maxDuration) {
                    showToast("下载超时，请重试")
                    _updateProgress.value = -1
                    return@launch
                }

                // 基线指数趋近 93%：约 1 秒 40%、2 秒 65%、5 秒 86%
                val floor = (93f * (1f - kotlin.math.exp(-elapsed / 1700f))).toInt().coerceIn(0, 93)
                val target = if (actual == 100) 100 else maxOf(floor, actual.coerceAtLeast(0))
                // 逐步逼近目标，基线/真实值切换时不回退、不突跳
                val step = maxOf(1.1f, (target - shown) * 0.20f)
                if (target > shown) shown = minOf(target.toFloat(), shown + step)

                _updateProgress.value = shown.toInt().coerceIn(0, 99)

                if (actual == 100 && shown >= 99f) {
                    _updateProgress.value = 100
                    // 让 100% 停留片刻，再拉起系统安装界面
                    kotlinx.coroutines.delay(450)
                    suppressNextAutoLock()
                    val ok = updateManager.installApk(getApplication(), updateManager.apkFile(info))
                    if (!ok) showToast("安装文件已丢失，请重新下载")
                    return@launch
                }
            }
            } finally {
                downloadJob = null
                activeDownloadId = -1L
            }
        }
    }

    /** 下载已完成，重新拉起系统安装界面（不重新下载） */
    fun installDownloaded(info: VersionInfo) {
        suppressNextAutoLock()
        val ok = updateManager.installApk(getApplication(), updateManager.apkFile(info))
        if (!ok) showToast("安装文件已丢失，请重新下载")
    }
}

/** 日期差计算 */
fun calcDays(targetISO: String, includeStartDay: Boolean = false): DayInfo {
    val target = com.dailyrecord.app.util.parseDateLoose(targetISO) ?: return DayInfo(false, 0, false, false)
    val today = LocalDate.now()
    val d = java.time.temporal.ChronoUnit.DAYS.between(today, target).toInt()
    // d>0 目标在未来=倒数(倒数d天)；d<0 目标在过去=正数(正数|d|天，含起始日则+1)；d=0 就是今天
    val days = if (d < 0 && includeStartDay) kotlin.math.abs(d) + 1 else kotlin.math.abs(d)
    return DayInfo(true, days, d > 0, d == 0)
}
