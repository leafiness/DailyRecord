#!/usr/bin/env node
/**
 * 「日常记录」一键发版脚本
 *
 * 用法:
 *   node scripts/release.mjs <版本号> [更新说明1] [更新说明2] ...
 *   例: node scripts/release.mjs 1.3.0 "新增XX功能" "修复YY问题"
 *
 * 自动完成:
 *   1. 递增 buildNumber（在当前 assets/version.json 基础上 +1）
 *   2. 更新 app/build.gradle.kts 的 versionName / versionCode
 *   3. 更新 UpdateManager.kt 的 LOCAL_VERSION / LOCAL_BUILD
 *   4. 更新 assets/version.json 与 update-source/version.json（version/buildNumber/apkUrl/changelog/publishedAt）
 *   5. gradlew assembleRelease 编译正式签名包
 *   6. 产出 daily-record-v<版本>-release.apk 并复制到 update-source/
 *   7. 校验本地与更新源 SHA256 一致
 *
 * 跑完后仍需「发布更新源」这一步（由 WorkBuddy 调用发布能力完成），脚本会在结尾提示。
 */
import fs from "node:fs";
import path from "node:path";
import crypto from "node:crypto";
import { execSync } from "node:child_process";

// 自包含路径：全部基于脚本自身位置推导，整个文件夹搬到任何位置都能用，不依赖任何外部对话目录
const PROJECT = path.resolve(import.meta.dirname, "../.."); // .../日常记录APP
const WORKSPACE = path.resolve(PROJECT, "..");              // 工作区根（含 tools/）
const APP = path.join(PROJECT, "android");
const UPDATE_SRC = path.join(PROJECT, "update-source");
const TOOLS = path.join(WORKSPACE, "工具");
const BASE = "https://daily-record-updates-v221.app.workbuddy.host";
const SHARECODE = "H73H56FD7Q";

const version = process.argv[2];
if (!version || !/^\d+\.\d+\.\d+$/.test(version)) {
  console.error("用法: node scripts/release.mjs <major.minor.patch> [更新说明...]");
  console.error("例如: node scripts/release.mjs 1.3.0 \"新增导出分享\" \"修复统计偶发错位\"");
  process.exit(1);
}
const changelogArgs = process.argv.slice(3);

// 基准版本信息：当前工程已改为纯网络更新（无 assets 兜底），以 update-source/version.json 为基准
const srcVjPath = path.join(UPDATE_SRC, "version.json");
const assetsVjPath = path.join(APP, "app/src/main/assets/version.json");
const baseVj = JSON.parse(fs.readFileSync(srcVjPath, "utf8"));
const buildNumber = (baseVj.buildNumber || 0) + 1;
const apkName = `daily-record-v${version}-release.apk`;
const apkUrl = `${BASE}/${apkName}?sharecode=${SHARECODE}`;
const changelog = changelogArgs.length ? changelogArgs : baseVj.changelog || [];
// 发版时间精确到小时分钟（本地时间，避免 UTC 与北京时间差 8 小时）
const _pd = new Date();
const _p2 = (n) => String(n).padStart(2, "0");
const publishedAt = `${_pd.getFullYear()}-${_p2(_pd.getMonth() + 1)}-${_p2(_pd.getDate())} ${_p2(_pd.getHours())}:${_p2(_pd.getMinutes())}`;

console.log(`\n=== 发版 v${version} (build ${buildNumber}) ===\n`);

// 1. build.gradle.kts
const gradlePath = path.join(APP, "app/build.gradle.kts");
let gradle = fs.readFileSync(gradlePath, "utf8");
gradle = gradle.replace(/versionCode\s*=\s*\d+/, `versionCode = ${buildNumber}`);
gradle = gradle.replace(/versionName\s*=\s*"[^"]*"/, `versionName = "${version}"`);
fs.writeFileSync(gradlePath, gradle);
console.log(`[1/6] build.gradle.kts -> versionCode=${buildNumber}, versionName="${version}"`);

// 2. UpdateManager.kt
const umPath = path.join(APP, "app/src/main/java/com/dailyrecord/app/util/UpdateManager.kt");
let um = fs.readFileSync(umPath, "utf8");
um = um.replace(/const\s+val\s+LOCAL_VERSION\s*=\s*"[^"]*"/, `const val LOCAL_VERSION = "${version}"`);
um = um.replace(/const\s+val\s+LOCAL_BUILD\s*=\s*\d+/, `const val LOCAL_BUILD = ${buildNumber}`);
fs.writeFileSync(umPath, um);
console.log(`[2/6] UpdateManager.kt -> LOCAL_VERSION="${version}", LOCAL_BUILD=${buildNumber}`);

// 3. version.json（写 update-source；若工程存在 assets 目录则同步写入兜底副本）
const vj = {
  version,
  buildNumber,
  publishedAt,
  changelog,
  minSupported: baseVj.minSupported ?? "1.0.0",
  force: baseVj.force ?? false,
  apkUrl,
  note: baseVj.note ?? "在线更新源由 WorkBuddy 应用发布托管；version.json 与 APK 均通过 sharecode 直链访问。",
};
const vjStr = JSON.stringify(vj, null, 2) + "\n";
fs.writeFileSync(srcVjPath, vjStr);
const hasAssets = fs.existsSync(path.dirname(assetsVjPath));
if (hasAssets) fs.writeFileSync(assetsVjPath, vjStr);
console.log(`[3/6] version.json 已更新 (${hasAssets ? "update-source + assets" : "仅 update-source"}，apkUrl -> ${apkName})`);

// 3b. 更新历史日志 history.json：把本次版本的精确 changelog 写入（覆盖同版本旧条目），按版本倒序
const histPath = path.join(UPDATE_SRC, "history.json");
let history = [];
if (fs.existsSync(histPath)) {
  try { history = JSON.parse(fs.readFileSync(histPath, "utf8")); } catch { history = []; }
}
const verCmp = (a, b) => {
  const pa = a.split(".").map(Number), pb = b.split(".").map(Number);
  for (let i = 0; i < 3; i++) { const d = (pa[i] || 0) - (pb[i] || 0); if (d) return d < 0 ? -1 : 1; }
  return 0;
};
const histEntry = {
  version, buildNumber, publishedAt, changelog,
  title: changelog.join(" / "),
};
const histIdx = history.findIndex((e) => e.version === version);
if (histIdx >= 0) history[histIdx] = histEntry; else history.push(histEntry);
history.sort((a, b) => verCmp(b.version, a.version));
fs.writeFileSync(histPath, JSON.stringify(history, null, 2) + "\n", "utf8");
console.log(`[3b] history.json 已追加 v${version}（共 ${history.length} 个版本）`);

// 4. 编译
const env = {
  ...process.env,
  JAVA_HOME: path.join(TOOLS, "jdk21"),
  ANDROID_HOME: path.join(TOOLS, "android-sdk"),
  ANDROID_SDK_ROOT: path.join(TOOLS, "android-sdk"),
  GRADLE_USER_HOME: path.join(TOOLS, "gradle-home"),
  // v2.15.0：云 VM 为 Windows Server 2016，Gradle 9.6 的 gradle-fileevents.dll 加载失败。
  // NativeServices 从 JVM system property 读取该开关，必须用 JAVA_TOOL_OPTIONS 注入启动 JVM。
  JAVA_TOOL_OPTIONS: "-Dorg.gradle.native=false",
};
// 编译不联网：剔除代理变量，保持与「手动 PowerShell 编译」成功路径一致的环境。
// （[7/7] 的 git push 走 gitRun，默认继承 process.env，不受这里影响。）
for (const k of Object.keys(env)) {
  if (/proxy/i.test(k)) delete env[k];
}

const GRADLEW = "cmd /c gradlew.bat";
const BUILD_TIMEOUT = 15 * 60 * 1000;
const stopDaemons = () => {
  console.log("      清理 Gradle/AAPT2 daemon ...");
  try {
    execSync(`${GRADLEW} --stop`, { cwd: APP, env, stdio: "pipe", timeout: 60000 });
  } catch { /* --stop 返回非零可忽略，清理尽力而为 */ }
};
const build = () => execSync(`${GRADLEW} assembleRelease -x lintVitalRelease`, {
  cwd: APP,
  env,
  stdio: "inherit",
  timeout: BUILD_TIMEOUT,
});

console.log("[4/6] 正在编译 assembleRelease ...");
// 关键修复：此前脚本直接复用上一次编译残留的 Gradle/AAPT2 daemon 以省冷启动时间，
// 但在 Windows Server 2016 上，紧接前一次编译复用 daemon 会偶发
// "AAPT2 ... Daemon startup failed (Windows Universal C Runtime)"。
// 手动先 --stop 再编译每次都成功，故这里强制清理后编译；若仍失败则清理并重试一次。
stopDaemons();
try {
  build();
} catch (e) {
  console.error("      首次编译失败，清理 daemon 后自动重试一次 ...");
  stopDaemons();
  try {
    build();
  } catch (e2) {
    console.error("\n编译失败（已重试一次），请查看上方 Gradle 输出。已更新的版本号文件需手动回滚或修复后重跑。");
    process.exit(1);
  }
}

// 5. 复制 APK
const builtApk = path.join(APP, "app/build/outputs/apk/release/app-release.apk");
if (!fs.existsSync(builtApk)) {
  console.error(`\n未找到产物: ${builtApk}`);
  process.exit(1);
}
const destRoot = path.join(APP, apkName);
const destSrc = path.join(UPDATE_SRC, apkName);
fs.copyFileSync(builtApk, destRoot);
fs.copyFileSync(builtApk, destSrc);
console.log(`[5/6] APK 已产出:\n      ${destRoot}\n      ${destSrc}`);

// 6. 校验
const sha = (p) => crypto.createHash("sha256").update(fs.readFileSync(p)).digest("hex");
const s1 = sha(destRoot);
const s2 = sha(destSrc);
const size = fs.statSync(destRoot).size;
// 构建完成后把真实包大小写回版本清单，供更新页与 App 更新弹窗展示
vj.apkSize = size;
const vjWithSize = JSON.stringify(vj, null, 2) + "\n";
fs.writeFileSync(srcVjPath, vjWithSize);
if (hasAssets) fs.writeFileSync(assetsVjPath, vjWithSize);
console.log(`[6/6] 校验:\n      大小 = ${size} bytes (${(size / 1048576).toFixed(2)} MB)\n      SHA256 = ${s1}\n      一致 = ${s1 === s2 ? "✅" : "❌"}`);

// 7. 同步 GitHub（用户要求：以后每个版本都同步到仓库）
// ROOT 必须是 PROJECT（日常记录APP，含 .git），不能用 APP/../..（那是工作区根）
const ROOT = PROJECT;
const gitRun = (args, timeoutMs = 60000) => {
  try {
    return execSync(`git ${args}`, { cwd: ROOT, encoding: "utf8", stdio: "pipe", timeout: timeoutMs });
  } catch (e) {
    const out = (e.stdout || "") + (e.stderr || "");
    return e.killed || e.signal === "SIGTERM" ? out + "\n(push 超时，已终止)" : out;
  }
};
console.log("[7/7] 同步 GitHub ...");
gitRun("add -A");
const commitMsg = `v${version}: ${changelog.join(" / ")}`;
const commitOut = gitRun(`commit -m "${commitMsg.replace(/"/g, '\\"')}"`);
if (/1 file changed|files changed/.test(commitOut)) {
  console.log(`      本地提交: ${commitMsg}`);
} else {
  console.log("      无改动可提交（或已提交）");
}
const pushOut = gitRun("push origin HEAD:main", 20000);
if (/fatal|error|rejected/i.test(pushOut)) {
  console.log(`      ⚠️ 推送未完成（网络/凭证问题），本地提交已保留，网络恢复后执行: git push origin HEAD:main`);
  console.log(`      详情: ${pushOut.trim().split("\n")[0]}`);
} else {
  console.log("      ✅ 已推送到 GitHub origin/main");
}

console.log(`
=== 本地发版完成 ===
版本: v${version} (build ${buildNumber})
产物: ${apkName}

⚠️ 还差最后一步：发布更新源
   update-source/ 的改动还没上线。请让 WorkBuddy 执行「发布更新源」，
   否则线上 version.json 仍是旧版本，用户收不到更新提示。
`);
