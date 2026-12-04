package com.dailyrecord.app.ui.screens
import com.dailyrecord.app.ui.noRippleClickable

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import com.dailyrecord.app.AppViewModel
import com.dailyrecord.app.ImportPayload
import com.dailyrecord.app.ui.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun SettingsScreen(vm: AppViewModel, nav: NavController) {
    val settings by vm.settings.collectAsState()
    val changelog by vm.aboutChangelog.collectAsState()
    var dialog by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(dialog) { if (dialog == "about") vm.loadAboutChangelog() }
    var accentInput by remember { mutableStateOf("") }
    var delayInput by remember { mutableStateOf("") }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = Sp.TabSpace)) {
        ScreenTopBar(title = "我的", subtitle = "把私密好好收起来")
        Column(Modifier.padding(horizontal = Sp.PagePadding)) {
            Spacer(Modifier.height(Sp.PageTop))
            // 头像卡（设计稿 P6）
            GlassCard(onClick = { dialog = "about" }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(52.dp).background(LocalTokens.current.Accent.copy(alpha = 0.16f), RoundedCornerShape(50)), contentAlignment = Alignment.Center) {
                        Icon(Icons.Outlined.Favorite, contentDescription = null, tint = LocalTokens.current.Accent, modifier = Modifier.size(28.dp))
                    }
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text("亲爱的你", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = LocalTokens.current.Text)
                        Text("🔒 数据仅存于本机 · 私密安全", fontSize = 12.sp, color = LocalTokens.current.TextSecondary)
                    }
                    Text("›", fontSize = 20.sp, color = LocalTokens.current.TextSecondary)
                }
            }
            Spacer(Modifier.height(Sp.BlockGap))
            // 外观
            SectionTitle("外观", compact = true)
            GlassCard {
                SettingRow(Icons.Outlined.Brightness6, "深浅模式", when (settings.themeMode) { "dark" -> "深色"; "light" -> "浅色"; else -> "跟随系统" }, showDivider = true) { dialog = "theme" }
                SettingRow(Icons.Outlined.Palette, "主题色", if (settings.accentColor.isBlank()) "冷靛蓝（默认）" else settings.accentColor, showDivider = true) { dialog = "accent" }
                SettingRow(Icons.Outlined.BlurOn, "界面材质", if (settings.uiMaterial == com.dailyrecord.app.ui.MATERIAL_CRYSTAL) "晶透磨砂" else "经典毛玻璃", showDivider = true) { dialog = "material" }
                SettingSwitchRow(Icons.Outlined.ExpandMore, "上滑隐藏导航栏", "上滑收起 / 下滑显示底部栏", settings.autoHideNav, showDivider = false) { vm.setAutoHideNav(it) }
            }
            Spacer(Modifier.height(Sp.BlockGap))
            // 隐私与安全
            SectionTitle("隐私与安全", compact = true)
            GlassCard {
                SettingSwitchRow(Icons.Outlined.Lock, "应用锁", settings.lockMethod.let { if (it == "biometric") "系统指纹 · 后台 ${delayLabel(settings.lockDelaySec)}加锁" else "4 位密码 · 后台 ${delayLabel(settings.lockDelaySec)}加锁" }, settings.autoLockEnabled, showDivider = true) {
                    if (it && settings.lockPin.isBlank()) { dialog = "pin" } else vm.setAutoLock(it)
                }
                SettingRow(Icons.Outlined.Fingerprint, "解锁方式", if (settings.lockMethod == "biometric") (if (vm.canUseBiometric()) "系统指纹（可回落密码）" else "系统指纹不可用，将用密码") else "4 位数字密码", showDivider = true) { dialog = "lockMethod" }
                SettingRow(Icons.Outlined.Timer, "后台加锁延时", delayLabel(settings.lockDelaySec), showDivider = true) { dialog = "lockDelay" }
                SettingSwitchRow(Icons.Outlined.VisibilityOff, "隐私模式", "一键隐藏敏感内容", settings.privacyOn, showDivider = true) { vm.togglePrivacy() }
                SettingRow(
                    Icons.Outlined.Shield,
                    if (settings.lockPin.isBlank()) "设置解锁密码" else "修改解锁密码",
                    if (settings.lockPin.isBlank()) "未设置密码" else "需验证当前密码，仅存本机",
                    showDivider = false,
                ) { dialog = "pin" }
            }
            Spacer(Modifier.height(Sp.BlockGap))
            // 数据管理
            SectionTitle("数据管理", compact = true)
            GlassCard {
                SettingRow(Icons.Outlined.FileDownload, "数据导入与导出", "Excel / JSON 备份与恢复（含月经数据）", showDivider = true) { nav.navigate("export") }
                SettingRow(Icons.Outlined.DeleteOutline, "清空所有数据", "不可恢复，请谨慎操作", danger = true, showDivider = false) { dialog = "clear" }
            }
            Spacer(Modifier.height(Sp.BlockGap))
            // 关于
            SectionTitle("关于", compact = true)
            GlassCard {
                SettingRow(Icons.Outlined.FavoriteBorder, "关于我们", "日常记录 · 私密生活记录", showDivider = true) { dialog = "about" }
                SettingRow(Icons.Outlined.Info, "当前版本", "v${com.dailyrecord.app.util.LOCAL_VERSION} (build ${com.dailyrecord.app.util.LOCAL_BUILD}) · 点此检查更新", showDivider = false) { vm.checkUpdate(true) }
            }
            Spacer(Modifier.height(16.dp))
        }
    }

    when (dialog) {
        "about" -> GlassDialog("关于我们", onDismiss = { dialog = null }) {
            Text("日常记录 · 私密生活记录", fontSize = 15.sp, fontWeight = FontWeight.Medium, color = LocalTokens.current.Text)
            Spacer(Modifier.height(8.dp))
            Text(
                "版本 v${com.dailyrecord.app.util.LOCAL_VERSION} (build ${com.dailyrecord.app.util.LOCAL_BUILD})",
                fontSize = 12.sp, color = LocalTokens.current.TextSecondary,
            )
            Spacer(Modifier.height(12.dp))
            Text("本次更新", fontSize = 12.5.sp, fontWeight = FontWeight.Medium, color = LocalTokens.current.Text)
            Spacer(Modifier.height(6.dp))
            if (changelog.isEmpty()) {
                Text("更新日志读取中或暂不可用", fontSize = 11.5.sp, color = LocalTokens.current.TextSecondary)
            } else {
                changelog.take(8).forEachIndexed { i, item ->
                    Text("${i + 1}. $item", fontSize = 11.5.sp, color = LocalTokens.current.TextSecondary, lineHeight = 17.sp)
                }
            }
            Spacer(Modifier.height(12.dp))
            Text(
                "所有数据仅保存在你的设备本地，不会上传云端。应用锁密码只存本机；指纹验证由手机系统完成，App 不接触指纹信息。导出的备份为明文，请妥善保管。",
                fontSize = 11.5.sp, color = LocalTokens.current.TextSecondary, lineHeight = 18.sp,
            )
            Spacer(Modifier.height(14.dp))
            PrimaryButton("我知道了") { dialog = null }
        }
        "theme" -> GlassDialog("深浅模式", onDismiss = { dialog = null }) {
            listOf("跟随系统" to "follow_system", "浅色" to "light", "深色" to "dark").forEach { (label, value) ->
                Text((if (value == settings.themeMode) "✓ " else "") + label, fontSize = 14.sp, color = LocalTokens.current.Text, modifier = Modifier.fillMaxWidth().noRippleClickable { vm.setTheme(value); dialog = null }.padding(vertical = 10.dp))
            }
        }
        "material" -> GlassDialog("界面材质", onDismiss = { dialog = null }) {
            val options = listOf(
                Triple(com.dailyrecord.app.ui.MATERIAL_CLASSIC, "经典毛玻璃", "柔和渐变雾面，通透省电"),
                Triple(com.dailyrecord.app.ui.MATERIAL_CRYSTAL, "晶透磨砂", "COUI 车机风格：浅灰底 + 纯白卡片 + 悬浮胶囊底栏"),
            )
            options.forEach { (value, label, desc) ->
                val selected = value == settings.uiMaterial
                Row(
                    Modifier.fillMaxWidth().noRippleClickable { vm.setMaterial(value); dialog = null }.padding(vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(if (selected) "✓ " else "  ", fontSize = 15.sp, color = LocalTokens.current.Accent)
                    Column(Modifier.weight(1f)) {
                        Text(label, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = LocalTokens.current.Text)
                        Text(desc, fontSize = 11.5.sp, color = LocalTokens.current.TextSecondary)
                    }
                }
            }
        }
        "accent" -> GlassDialog("选择主题色", onDismiss = { dialog = null }) {
            ColorGrid(if (settings.accentColor.isBlank()) "#4F6BED" else settings.accentColor) { vm.setAccent(it); dialog = null }
            Spacer(Modifier.height(10.dp))
            FieldLabel("自定义 HEX（留空恢复默认）")
            GlassTextField(accentInput, { accentInput = it }, "#4F6BED")
            Spacer(Modifier.height(12.dp))
            DialogActions(onCancel = { dialog = null }, onConfirm = { vm.setAccent(accentInput.trim()); dialog = null })
        }
        "lockMethod" -> GlassDialog("解锁方式", onDismiss = { dialog = null }) {
            Text("选择应用锁的验证方式。指纹验证由手机系统提供，App 不保存任何指纹信息。", fontSize = 11.5.sp, color = LocalTokens.current.TextSecondary, lineHeight = 17.sp)
            Spacer(Modifier.height(10.dp))
            listOf("4 位数字密码" to "pin", "系统指纹（失败可回落密码）" to "biometric").forEach { (label, value) ->
                Text(
                    (if (value == settings.lockMethod) "✓ " else "  ") + label,
                    fontSize = 14.sp, color = LocalTokens.current.Text,
                    modifier = Modifier.fillMaxWidth().noRippleClickable { vm.setLockMethod(value); dialog = null }.padding(vertical = 10.dp),
                )
            }
            if (!vm.canUseBiometric()) {
                Spacer(Modifier.height(6.dp))
                Text("本机未录入指纹或不支持生物识别，选择指纹后会自动改用密码解锁。", fontSize = 11.sp, color = LocalTokens.current.TextSecondary, lineHeight = 16.sp)
            }
        }
        "lockDelay" -> GlassDialog("后台加锁延时", onDismiss = { dialog = null }) {
            Text("切到后台多久后自动上锁。延时期间切回应用会取消加锁。", fontSize = 11.5.sp, color = LocalTokens.current.TextSecondary, lineHeight = 17.sp)
            Spacer(Modifier.height(8.dp))
            listOf(0 to "立即", 10 to "10 秒", 30 to "30 秒", 60 to "1 分钟", 300 to "5 分钟", 900 to "15 分钟").forEach { (sec, label) ->
                Text(
                    (if (sec == settings.lockDelaySec) "✓ " else "  ") + label,
                    fontSize = 14.sp, color = LocalTokens.current.Text,
                    modifier = Modifier.fillMaxWidth().noRippleClickable { vm.setLockDelay(sec); dialog = null }.padding(vertical = 8.dp),
                )
            }
            Spacer(Modifier.height(8.dp))
            FieldLabel("自定义秒数（0–86400）")
            GlassTextField(delayInput, { delayInput = it.filter { c -> c.isDigit() }.take(5) }, "例如 45")
            Spacer(Modifier.height(12.dp))
            DialogActions(onCancel = { dialog = null }, confirmText = "保存", onConfirm = {
                delayInput.toIntOrNull()?.let { vm.setLockDelay(it) }
                dialog = null
            })
        }
        "pin" -> GlassDialog(if (settings.lockPin.isBlank()) "设置 4 位解锁密码" else "修改解锁密码", onDismiss = { dialog = null }) {
            var oldPin by remember { mutableStateOf("") }
            var newPin by remember { mutableStateOf("") }
            if (settings.lockPin.isNotBlank()) {
                FieldLabel("当前密码")
                GlassTextField(oldPin, { if (it.length <= 4) oldPin = it }, "4 位数字")
                Spacer(Modifier.height(8.dp))
            }
            FieldLabel("新密码")
            GlassTextField(newPin, { if (it.length <= 4) newPin = it }, "4 位数字")
            Spacer(Modifier.height(6.dp))
            Text("密码仅保存在本机，忘记后可清除应用数据重置。", fontSize = 11.sp, color = LocalTokens.current.TextSecondary)
            DialogActions(onCancel = { dialog = null }, confirmText = "保存", onConfirm = {
                if (settings.lockPin.isNotBlank() && oldPin != settings.lockPin) {
                    vm.showToastAt("当前密码不正确")
                    return@DialogActions
                }
                if (newPin.length == 4) {
                    vm.setPin(newPin)
                    if (settings.lockPin.isBlank()) vm.setAutoLock(true)
                    dialog = null
                } else {
                    vm.showToastAt("请输入 4 位数字密码")
                }
            })
        }
        "clear" -> GlassDialog("清空所有数据", onDismiss = { dialog = null }) {
            Text("这将永久删除全部倒数日、日记记录和标签，且不可恢复。确定继续吗？", fontSize = 14.sp, color = LocalTokens.current.Text)
            DialogActions(onCancel = { dialog = null }, confirmText = "确定清空", onConfirm = { vm.clearAllData(); dialog = null }, confirmFirst = true)
        }
    }
}

/** 带前置线性图标 + 分割线的设置项 */
@Composable private fun SettingRow(icon: ImageVector, label: String, sub: String, danger: Boolean = false, showDivider: Boolean, onClick: () -> Unit) {
    val t = LocalTokens.current
    Column {
        Row(Modifier.fillMaxWidth().noRippleClickable { onClick() }.padding(vertical = 12.dp, horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(34.dp).background(if (danger) t.Danger.copy(alpha = 0.12f) else t.Accent.copy(alpha = 0.10f), RoundedCornerShape(10.dp)), contentAlignment = Alignment.Center) {
                Icon(icon, contentDescription = null, tint = if (danger) t.Danger else t.Accent, modifier = Modifier.size(19.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(label, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = if (danger) t.Danger else t.Text)
                if (sub.isNotBlank()) Text(sub, fontSize = 11.5.sp, color = t.TextSecondary)
            }
            Icon(Icons.Outlined.ChevronRight, contentDescription = null, tint = t.TextSecondary, modifier = Modifier.size(18.dp))
        }
        if (showDivider) Box(Modifier.fillMaxWidth().height(1.dp).padding(start = 60.dp).background(t.Divider))
    }
}

@Composable private fun SettingSwitchRow(icon: ImageVector, label: String, sub: String, checked: Boolean, showDivider: Boolean, onChange: (Boolean) -> Unit) {
    val t = LocalTokens.current
    Column {
        Row(Modifier.fillMaxWidth().noRippleClickable { onChange(!checked) }.padding(vertical = 12.dp, horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(34.dp).background(t.Accent.copy(alpha = 0.10f), RoundedCornerShape(10.dp)), contentAlignment = Alignment.Center) {
                Icon(icon, contentDescription = null, tint = t.Accent, modifier = Modifier.size(19.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(label, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = t.Text)
                Text(sub, fontSize = 11.5.sp, color = t.TextSecondary)
            }
            Box(Modifier.size(44.dp, 24.dp).background(if (checked) t.Accent else t.TextSecondary.copy(alpha = 0.42f), RoundedCornerShape(12.dp)), contentAlignment = if (checked) Alignment.CenterEnd else Alignment.CenterStart) {
                Box(Modifier.size(20.dp).padding(2.dp).background(Color.White, RoundedCornerShape(50)))
            }
        }
        if (showDivider) Box(Modifier.fillMaxWidth().height(1.dp).padding(start = 60.dp).background(t.Divider))
    }
}

@Composable
fun ExportScreen(vm: AppViewModel, nav: NavController) {
    val scope = rememberCoroutineScope()
    val ctx = LocalContext.current
    val c by vm.countdowns.collectAsState()
    val r by vm.records.collectAsState()

    var busy by remember { mutableStateOf(false) }
    var savedName by remember { mutableStateOf<String?>(null) }
    // 等用户选好保存位置后写入的数据
    var pendingExcel by remember { mutableStateOf<ByteArray?>(null) }
    var pendingJson by remember { mutableStateOf<String?>(null) }
    var pendingName by remember { mutableStateOf("") }
    var pendingImport by remember { mutableStateOf<ImportPayload?>(null) }

    fun save(uri: android.net.Uri, bytes: ByteArray, name: String) {
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    ctx.contentResolver.openOutputStream(uri)?.use { it.write(bytes) } ?: error("无法打开目标文件")
                }.isSuccess
            }
            if (ok) {
                savedName = name
                vm.showToastAt("已导出：$name")
            } else {
                vm.showToastAt("导出失败，请换个位置重试")
            }
        }
    }

    val excelLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"),
    ) { uri ->
        val data = pendingExcel
        pendingExcel = null
        if (uri != null && data != null) save(uri, data, pendingName)
    }

    val jsonLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        val text = pendingJson
        pendingJson = null
        if (uri != null && text != null) save(uri, text.toByteArray(Charsets.UTF_8), pendingName)
    }

    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            busy = true
            val payload = withContext(Dispatchers.IO) {
                runCatching {
                    ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() }?.let { bytes ->
                        vm.prepareImport(bytes, ctx.contentResolver.getType(uri) ?: "")
                    }
                }.getOrElse { e ->
                    vm.showToastAt("导入失败：${e.message ?: "文件格式不正确"}")
                    null
                }
            }
            busy = false
            if (payload != null) {
                if (payload.countdowns.isEmpty() && payload.records.isEmpty() && payload.tags.isEmpty() && payload.categories.isEmpty() && payload.periods.isEmpty()) {
                    vm.showToastAt("文件中没有可导入的数据")
                } else {
                    pendingImport = payload
                }
            }
        }
    }

    SubPage(title = "数据导入与导出", onBack = { nav.popBackStack() }) {
            GlassCard {
                Text("安心备份，隐私不泄露", fontSize = 15.sp, fontWeight = FontWeight.Medium, color = LocalTokens.current.Text)
                Spacer(Modifier.height(6.dp))
                Text(
                    "所有数据默认只存在本机，月经数据默认包含在备份中，无需额外选择。导出时可自行选择保存位置（如「下载」或网盘），导出内容为明文，请妥善保管。",
                    fontSize = 12.sp, color = LocalTokens.current.TextSecondary, lineHeight = 18.sp,
                )
            }
            Spacer(Modifier.height(Sp.BlockGap))
            SectionTitle("数据概览")
            GlassCard { Text("倒数日 ${vm.maskNumber(c.size)} 条 · 亲密记录 ${vm.maskNumber(r.size)} 条", fontSize = 14.sp, color = LocalTokens.current.Text) }

            Spacer(Modifier.height(16.dp))
            SectionTitle("导出格式")
            PrimaryButton(if (busy) "正在生成…" else "导出为 Excel 表格") {
                if (busy) return@PrimaryButton
                scope.launch {
                    busy = true
                    val bytes = runCatching { withContext(Dispatchers.IO) { vm.buildExcel() } }.getOrNull()
                    busy = false
                    if (bytes == null || bytes.isEmpty()) {
                        vm.showToastAt("生成失败，请重试")
                    } else {
                        pendingExcel = bytes
                        val name = vm.exportFileName("xlsx")
                        pendingName = name
                        vm.suppressNextAutoLock()   // 选完保存位置回到 App 不重新上锁
                        excelLauncher.launch(name)
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                "包含「倒数日 / 亲密记录 / 标签」三个工作表，表头已冻结；可用 Excel、WPS、Numbers 直接打开。",
                fontSize = 11.5.sp, color = LocalTokens.current.TextSecondary, lineHeight = 17.sp,
            )

            Spacer(Modifier.height(Sp.BlockGap))
            SecondaryButton("导出为 JSON 备份") {
                if (busy) return@SecondaryButton
                scope.launch {
                    busy = true
                    val text = runCatching { vm.buildJson() }.getOrNull()
                    busy = false
                    if (text == null) {
                        vm.showToastAt("生成失败，请重试")
                    } else {
                        pendingJson = text
                        val name = vm.exportFileName("json")
                        pendingName = name
                        vm.suppressNextAutoLock()
                        jsonLauncher.launch(name)
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                "JSON 适合换机迁移或自己做二次处理，含解密后的备注文本。",
                fontSize = 11.5.sp, color = LocalTokens.current.TextSecondary, lineHeight = 17.sp,
            )

            Spacer(Modifier.height(16.dp))
            SectionTitle("导入数据")
            SecondaryButton(if (busy) "正在解析…" else "从 Excel / JSON 文件导入") {
                if (busy) return@SecondaryButton
                vm.suppressNextAutoLock()   // 系统文件选择器返回时不上锁
                importLauncher.launch(
                    arrayOf(
                        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                        "application/json",
                        "application/octet-stream",
                        "*/*",
                    )
                )
            }
            Spacer(Modifier.height(8.dp))
            Text(
                "识别本 App 导出的 Excel / JSON 文件，也可读取常见 Excel 表格（按标题行匹配列）。导入为追加，不会覆盖现有数据。",
                fontSize = 11.5.sp, color = LocalTokens.current.TextSecondary, lineHeight = 17.sp,
            )

            if (savedName != null) {
                Spacer(Modifier.height(Sp.BlockGap))
                GlassCard {
                    Text("上次导出成功", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = LocalTokens.current.Text)
                    Spacer(Modifier.height(4.dp))
                    Text(savedName!!, fontSize = 12.sp, color = LocalTokens.current.TextSecondary)
                }
            }

            Spacer(Modifier.height(16.dp))
            Text("提示：导出的文件含明文数据，请勿分享给他人。", fontSize = 12.sp, color = LocalTokens.current.TextSecondary)
    }

    if (pendingImport != null) {
            val p = pendingImport!!
            GlassDialog("确认导入", onDismiss = { pendingImport = null }) {
                Text(
                    "倒数日 ${p.countdowns.size} 条 · 亲密记录 ${p.records.size} 条 · 标签 ${p.tags.size} 条 · 分类 ${p.categories.size} 条 · 月经 ${p.periods.size} 条",
                    fontSize = 14.sp, color = LocalTokens.current.Text,
                )
                Spacer(Modifier.height(8.dp))
                Text("将追加到现有数据中，不会覆盖。确认后即可在当前设备查看。", fontSize = 12.sp, color = LocalTokens.current.TextSecondary, lineHeight = 18.sp)
                Spacer(Modifier.height(16.dp))
                DialogActions(
                    onCancel = { pendingImport = null },
                    confirmText = "确认导入",
                    onConfirm = {
                        pendingImport = null
                        scope.launch {
                                val count = withContext(Dispatchers.IO) {
                                    vm.commitImport(p)
                                    p.countdowns.size + p.records.size + p.tags.size + p.categories.size + p.periods.size
                                }
                            vm.showToastAt("已导入 $count 条数据")
                        }
                    },
                )
            }
    }
}

private fun delayLabel(sec: Int): String = when {
    sec <= 0 -> "立即"
    sec % 3600 == 0 -> "${sec / 3600} 小时"
    sec % 60 == 0 -> "${sec / 60} 分钟"
    else -> "${sec} 秒"
}

private fun parseHex(hex: String): Color = try { Color(("FF" + hex.trim().removePrefix("#")).toLong(16)) } catch (e: Exception) { Color(0xFF4F6BED) }
