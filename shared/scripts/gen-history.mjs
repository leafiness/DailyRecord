#!/usr/bin/env node
/**
 * 从 .workbuddy/memory 工作日志中提取所有发版记录，生成 update-source/history.json。
 * 用法: node scripts/gen-history.mjs
 *
 * 输出格式（按版本号倒序）:
 * [
 *   { "version": "2.13.3", "build": 145, "date": "2026-12-03", "title": "..." },
 *   ...
 * ]
 *
 * 说明：工作日志标题行包含版本号与改动摘要，是本工程唯一留存的历史来源。
 * 每条 title 即该版本的核心改动概述。发布脚本 release.mjs 会在发版时
 * 把「本次 changelog 全文」写入 history.json 覆盖同版本条目，保证逐条精确。
 */
import fs from "node:fs";
import path from "node:path";

const PROJECT = path.resolve(import.meta.dirname, "../.."); // 日常记录APP
const WORKSPACE = path.resolve(PROJECT, "..");
const MEMORY = path.join(WORKSPACE, ".workbuddy", "memory");
const OUT = path.join(PROJECT, "update-source", "history.json");

// 语义化版本比较：返回 -1/0/1
function cmpVer(a, b) {
  const pa = a.split(".").map(Number), pb = b.split(".").map(Number);
  for (let i = 0; i < 3; i++) {
    const d = (pa[i] || 0) - (pb[i] || 0);
    if (d !== 0) return d < 0 ? -1 : 1;
  }
  return 0;
}

const entries = new Map(); // version -> {version, build, date, title, source}
if (fs.existsSync(MEMORY)) {
  const files = fs.readdirSync(MEMORY).filter((f) => /^\d{4}-\d{2}-\d{2}\.md$/.test(f)).sort();
  for (const file of files) {
    const date = file.slice(0, 10);
    const lines = fs.readFileSync(path.join(MEMORY, file), "utf8").split(/\r?\n/);
    for (const raw of lines) {
      const line = raw.trim();
      // 只解析标题行（## / ### / # 开头），且包含版本号
      if (!/^#{1,3}\s/.test(line)) continue;
      const vm = line.match(/v?(\d+\.\d+\.\d+)/);
      if (!vm) continue;
      const version = vm[1];
      const bm = line.match(/build\s*(\d+)/i);
      const build = bm ? Number(bm[1]) : 0;
      // 去掉标题前缀标记，取可读描述
      let title = line
        .replace(/^#{1,3}\s*/, "")
        .replace(/「日常记录」/g, "")
        .replace(/日常记录APP\s*/g, "");
      // 跳过"未发版/尚未/中断/受阻"等非发布条目
      if (/未发版|尚未编译|未编译|未上线|中断|受阻|待.*发版|方案原型|接手开发/.test(title)) continue;
      // 去掉版本号本身和 build，避免重复
      title = title
        .replace(/v?\d+\.\d+\.\d+/g, "")
        .replace(/[（(]?build\s*\d+[）)]?/gi, "")
        .replace(/正式版发布|发版|正式发版|在线更新已上线|已上线|发布/g, "")
        // 去掉标题里的发版规则说明尾巴（",xxx升patch/minor/major" 之类）
        .replace(/[,，]?\s*(新功能|bug|Bug|BUG)?\s*(修复|新增功能|功能)?\s*升\s*(patch|minor|major)/gi, "")
        .replace(/[,，]\s*(同轮合并|已|本轮).*$/, "")
        // 去掉尾部残留的"新功能/结构调整""新功能升"等说明性短语
        .replace(/[,，]\s*(新功能|结构调整|bug修复|bug 修复|交互修正|样式调整|UI 小调整|修复).*$/gi, "")
        .replace(/[—\-–]+/g, " / ")
        .replace(/[（）()]/g, "")
        // 去掉行尾孤立的 + / ， 连接符
        .replace(/[\s+/，,]+$/, "")
        .replace(/\s*[/]\s*$/, "")
        .replace(/\s+/g, " ")
        .trim();
      if (!title) title = `版本 ${version}`;
      const prev = entries.get(version);
      // 优先保留有 build 的记录；同版本取信息更全的
      if (!prev || (build > 0 && prev.build === 0) || (date > prev.date)) {
        entries.set(version, { version, build: build || (prev?.build || 0), date, title, source: file });
      }
    }
  }
}

// 合并当前 version.json（最新版本用精确 changelog）
const vjPath = path.join(PROJECT, "update-source", "version.json");
if (fs.existsSync(vjPath)) {
  const vj = JSON.parse(fs.readFileSync(vjPath, "utf8"));
  const cur = entries.get(vj.version) || { version: vj.version, build: vj.buildNumber || 0, date: "", title: "" };
  cur.build = vj.buildNumber || cur.build;
  cur.date = (vj.publishedAt || cur.date).slice(0, 10);
  cur.changes = vj.changelog || [cur.title];
  entries.set(vj.version, cur);
}

// 若 history.json 已存在（含 release.mjs 追加的精确 changelog），优先保留其 changes
const HIST = OUT;
if (fs.existsSync(HIST)) {
  try {
    const old = JSON.parse(fs.readFileSync(HIST, "utf8"));
    for (const e of old) {
      const cur = entries.get(e.version);
      if (!cur) continue;
      if (Array.isArray(e.changelog) && e.changelog.length) cur.changes = e.changelog;
      else if (Array.isArray(e.changes) && e.changes.length) cur.changes = e.changes;
      if (e.publishedAt) cur.date = e.publishedAt.slice(0, 10);
      else if (e.date) cur.date = e.date;
    }
  } catch {}
}

// 统一字段：与 release.mjs 一致（version/buildNumber/publishedAt/changelog/title）
const list = [...entries.values()]
  .sort((a, b) => cmpVer(b.version, a.version))
  .map((e) => {
    const changes = Array.isArray(e.changes) && e.changes.length
      ? e.changes
      : [e.title];
    return {
      version: e.version,
      buildNumber: e.build,
      publishedAt: e.date,
      changelog: changes,
      title: e.title,
    };
  });

fs.writeFileSync(OUT, JSON.stringify(list, null, 2) + "\n", "utf8");
console.log(`生成 ${OUT}，共 ${list.length} 个版本 (${list[list.length - 1].version} ~ ${list[0].version})`);
