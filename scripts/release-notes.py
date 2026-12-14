#!/usr/bin/env python3
"""
FurFlix GitHub Release 说明生成器（零外部依赖）。

基于 Conventional Commits 从 `prev_tag..HEAD` 生成分组变更说明，并附带构建元信息、
APK SHA-256 校验和与安装提示。
"""

from __future__ import annotations

import argparse
import re
import subprocess
import sys
from typing import List, Tuple

RE_CONV = re.compile(r"^([a-z]+)(?:\([^)]+\))?!?:\s*(.+)$")
MAX_COMMITS_SHOWN = 100


def run_git(args: list[str]) -> Tuple[int, str]:
    proc = subprocess.run(
        ["git", *args],
        stdout=subprocess.PIPE,
        stderr=subprocess.PIPE,
        text=True,
        encoding="utf-8",
        errors="replace",
        check=False,
    )
    return proc.returncode, proc.stdout.strip()


def tag_exists_in_git(tag: str) -> bool:
    if not tag:
        return False
    code, _ = run_git(["rev-parse", "--verify", "--quiet", f"refs/tags/{tag}^{{commit}}"])
    return code == 0


def collect_commits(prev_tag: str) -> Tuple[List[Tuple[str, str]], bool]:
    """返回 [(short_sha, subject), ...] 及 prev_tag 是否在本地 git 历史中有效。"""
    has_prev = tag_exists_in_git(prev_tag)
    if has_prev:
        cmd = ["log", "--no-merges", "--pretty=format:%h%x1f%s", f"{prev_tag}..HEAD"]
    else:
        cmd = ["log", "--no-merges", "-n", "30", "--pretty=format:%h%x1f%s", "HEAD"]
    code, out = run_git(cmd)
    if code != 0 or not out:
        return [], has_prev

    commits: List[Tuple[str, str]] = []
    for line in out.splitlines():
        if "\x1f" not in line:
            continue
        short_sha, subject = line.split("\x1f", 1)
        commits.append((short_sha.strip(), subject.strip()))
    return commits, has_prev


def build_notes(
    tag: str,
    version_code: str,
    release_type: str,
    build_type: str,
    repo: str,
    sha: str,
    prev_tag: str,
    apk_name: str,
    apk_sha256: str,
    mapping_name: str = "",
) -> str:
    short_sha = sha[:7] if sha else ""
    lines: List[str] = []

    if release_type == "pre-release":
        lines.append("> 预发布构建（Pre-release）· 用于功能验证与尝鲜测试，如需稳定版请使用正式 Release。")
    else:
        lines.append("> 非官方 FurAffinity 客户端 · 社区分支 · 与 FurAffinity / IMVU Inc. 无隶属关系")
    lines.append("")

    build_desc = (
        "`v8a`（签名 Release APK，arm64-v8a）"
        if build_type == "v8a"
        else "`debug`（调试 APK，全 ABI，含 LeakCanary，debug 签名）"
    )
    channel_desc = "`pre-release`（预发布）" if release_type == "pre-release" else "`release`（正式版）"

    lines.extend(
        [
            "## 📦 构建信息",
            "",
            f"- **版本**: `{tag}` (`versionCode: {version_code}`)",
            f"- **发布渠道**: {channel_desc}",
            f"- **构建类型**: {build_desc}",
            f"- **提交**: `{short_sha}`",
            f"- **安装包**: `{apk_name}`",
            f"- **SHA-256**: `{apk_sha256}`",
        ]
    )
    if mapping_name:
        lines.append(f"- **R8 混淆映射**: `{mapping_name}`")
    lines.append("")

    commits, has_prev = collect_commits(prev_tag)
    total_commits = len(commits)
    truncated = total_commits > MAX_COMMITS_SHOWN
    shown = commits[:MAX_COMMITS_SHOWN]

    feats: List[str] = []
    fixes: List[str] = []
    others: List[str] = []

    for c_sha, subject in shown:
        m = RE_CONV.match(subject)
        entry = f"- {subject} (`{c_sha}`)"
        if m and m.group(1) == "feat":
            feats.append(entry)
        elif m and m.group(1) == "fix":
            fixes.append(entry)
        else:
            others.append(entry)

    if not shown:
        if has_prev and prev_tag:
            lines.append(f"_本构建相对 `{prev_tag}` 无新增代码提交（重新构建或切换构建类型）。_")
            lines.append("")
    else:
        if feats:
            lines.extend(["## ✨ 新特性", "", *feats, ""])
        if fixes:
            lines.extend(["## 🐛 修复", "", *fixes, ""])
        if others:
            lines.extend(["## 🔧 其他变更", "", *others, ""])
        if truncated:
            lines.append(
                f"_（仅展示最近 {MAX_COMMITS_SHOWN} 条，共 {total_commits} 条提交，完整列表见下方 Full Changelog。）_"
            )
            lines.append("")

    lines.append("## 📲 安装说明")
    lines.append("")
    if build_type == "v8a":
        lines.extend(
            [
                f"- 下载下方 `{apk_name}`（Android 8.0+，arm64-v8a 设备）。",
                "- 与既有正式版本同源签名，且 `versionCode` 单调递增，可直接覆盖安装并保留数据与登录状态。",
            ]
        )
    else:
        lines.extend(
            [
                f"- 下载下方 `{apk_name}`（Android 8.0+，全 ABI 调试包，内置 LeakCanary）。",
                "- 使用 debug 签名，与正式签名包不能直接覆盖安装；仅供开发与问题排查使用。",
            ]
        )
    lines.append("")

    if has_prev and prev_tag and repo:
        lines.append(f"**Full Changelog**: https://github.com/{repo}/compare/{prev_tag}...{tag}")
        lines.append("")

    return "\n".join(lines)


def main() -> int:
    parser = argparse.ArgumentParser(description="Generate FurFlix GitHub Release notes.")
    parser.add_argument("--tag", required=True)
    parser.add_argument("--version-code", required=True)
    parser.add_argument("--release-type", choices=("pre-release", "release"), required=True)
    parser.add_argument("--build-type", choices=("v8a", "debug"), required=True)
    parser.add_argument("--repo", default="")
    parser.add_argument("--sha", default="")
    parser.add_argument("--prev-tag", default="")
    parser.add_argument("--apk-name", required=True)
    parser.add_argument("--apk-sha256", required=True)
    parser.add_argument("--mapping-name", default="")
    parser.add_argument("--output", default="")
    args = parser.parse_args()

    md = build_notes(
        tag=args.tag,
        version_code=args.version_code,
        release_type=args.release_type,
        build_type=args.build_type,
        repo=args.repo,
        sha=args.sha,
        prev_tag=args.prev_tag,
        apk_name=args.apk_name,
        apk_sha256=args.apk_sha256,
        mapping_name=args.mapping_name,
    )

    if args.output:
        with open(args.output, "w", encoding="utf-8", newline="\n") as fh:
            fh.write(md)
    else:
        sys.stdout.write(md)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
