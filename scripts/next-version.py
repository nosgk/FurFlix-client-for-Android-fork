#!/usr/bin/env python3
"""
FurFlix 语义化版本号自动递增计算器（零外部依赖）。

规则（遵循 SemVer 2.0.0 预发布语义）：
  - 仅以本仓库已发布的非草稿 GitHub Releases 为版本基线，隔离上游遗留的 2 段
    标签（如 v1.6 / v1.6beta / v1.7beta）以及未来同步上游时可能引入的 git 标签。
  - 初始起点默认为 v1.1.2（通过 --floor 指定）：
      * pre-release（默认）：v1.1.2-pre.1 -> v1.1.2-pre.2 -> ...
      * release（转正）    ：v1.1.2
      * 正式版发布后下一次 ：默认 patch 进位至 v1.1.3-pre.1（或直接 v1.1.3）
      * 指定 minor / major ：相对上一正式版进位至 v1.2.0-* / v2.0.0-*；
        若当前已有更高的活跃预发布系列，默认 patch 会继续沿该系列递增或转正。
  - 若目标标签在远端 git 标签中已存在（如曾删除 Release 但残留孤立标签），自动
    顺延并输出告警，避免覆盖或指向旧提交。
  - Android versionCode 编码（严格单调递增，确保覆盖安装无降级冲突）：
      versionCode = major * 10_000_000 + minor * 100_000 + patch * 100 + slot
      其中 pre.N 占 slot = N（1..98），正式版占 slot = 99。
      示例：1.1.2-pre.1 -> 10100201；1.1.2 -> 10100299；1.1.3-pre.1 -> 10100301。
"""

from __future__ import annotations

import argparse
import json
import re
import sys
from dataclasses import dataclass
from typing import Any, Iterable, Optional, Sequence, Set, Tuple

RE_FLOOR = re.compile(r"^v?(\d+)\.(\d+)\.(\d+)$")
RE_SEMVER_3 = re.compile(r"^v(\d+)\.(\d+)\.(\d+)(?:-pre\.(\d+))?$")
# 兼容本仓库早期 2 段 Release 标签（如 v1.1）以生成首次发布变更日志范围
RE_ANY_RELEASE_TAG = re.compile(r"^v(\d+)\.(\d+)(?:\.(\d+))?(?:-pre\.(\d+))?$")

MAX_MAJOR = 209  # 209_99_999_99 = 2,099,999,999 < Android 2,100,000,000 上限
MAX_MINOR = 99
MAX_PATCH = 999
MAX_PRE = 98
STABLE_SLOT = 99


@dataclass(frozen=True)
class ComputedVersion:
    tag: str
    version_name: str
    version_code: int
    is_prerelease: bool
    prev_tag: str
    major: int
    minor: int
    patch: int
    pre_num: Optional[int]


def parse_floor(text: str) -> Tuple[int, int, int]:
    match = RE_FLOOR.match(text.strip())
    if not match:
        raise ValueError(f"Invalid --floor version '{text}'; expected X.Y.Z (e.g. 1.1.2)")
    return int(match.group(1)), int(match.group(2)), int(match.group(3))


def flatten_releases(raw: Any) -> list[dict[str, Any]]:
    """兼容扁平 JSON 数组与 `gh api --paginate --slurp` 的分页嵌套数组。"""
    if not isinstance(raw, list):
        raise ValueError("Releases JSON must be a list or list of lists")
    result: list[dict[str, Any]] = []
    for item in raw:
        if isinstance(item, list):
            for sub in item:
                if isinstance(sub, dict):
                    result.append(sub)
        elif isinstance(item, dict):
            result.append(item)
    return result


def compute_version_code(
    major: int,
    minor: int,
    patch: int,
    pre_num: Optional[int],
) -> int:
    if not (0 <= major <= MAX_MAJOR):
        raise ValueError(f"major={major} out of supported range 0..{MAX_MAJOR}")
    if not (0 <= minor <= MAX_MINOR):
        raise ValueError(f"minor={minor} out of supported range 0..{MAX_MINOR}")
    if not (0 <= patch <= MAX_PATCH):
        raise ValueError(f"patch={patch} out of supported range 0..{MAX_PATCH}")
    if pre_num is None:
        slot = STABLE_SLOT
    else:
        if not (1 <= pre_num <= MAX_PRE):
            raise ValueError(
                f"pre_num={pre_num} exceeds max {MAX_PRE} for {major}.{minor}.{patch}; "
                "please bump patch/minor/major or cut a release"
            )
        slot = pre_num
    return major * 10_000_000 + minor * 100_000 + patch * 100 + slot


def bump_triple(base: Tuple[int, int, int], bump: str) -> Tuple[int, int, int]:
    major, minor, patch = base
    if bump == "patch":
        return (major, minor, patch + 1)
    if bump == "minor":
        return (major, minor + 1, 0)
    if bump == "major":
        return (major + 1, 0, 0)
    raise ValueError(f"Unsupported bump level: {bump}")


def release_sort_key(tag: str) -> Optional[Tuple[int, int, int, int, int]]:
    """返回可用于 SemVer 大小比较的元组：(M, m, p, is_stable, pre_num)。"""
    match = RE_ANY_RELEASE_TAG.match(tag)
    if not match:
        return None
    major = int(match.group(1))
    minor = int(match.group(2))
    patch = int(match.group(3)) if match.group(3) is not None else 0
    if match.group(4) is None:
        return (major, minor, patch, 1, 0)
    return (major, minor, patch, 0, int(match.group(4)))


def compute_next_version(
    releases: Sequence[dict[str, Any]],
    existing_tags: Iterable[str],
    release_type: str = "pre-release",
    bump: str = "patch",
    floor: Tuple[int, int, int] = (1, 1, 2),
    warn_stream: Any = None,
) -> ComputedVersion:
    if release_type not in ("pre-release", "release"):
        raise ValueError(f"Unsupported release_type: {release_type}")
    if bump not in ("patch", "minor", "major"):
        raise ValueError(f"Unsupported bump: {bump}")

    tag_set: Set[str] = {t.strip() for t in existing_tags if t and t.strip()}

    stables: list[Tuple[int, int, int]] = []
    prereleases: list[Tuple[Tuple[int, int, int], int]] = []
    published_tags: list[Tuple[Tuple[int, int, int, int, int], str, bool]] = []

    for rel in releases:
        if rel.get("draft"):
            continue
        tag_name = (rel.get("tag_name") or "").strip()
        if not tag_name:
            continue

        sort_key = release_sort_key(tag_name)
        if sort_key is not None:
            is_stable_tag = sort_key[3] == 1 and not bool(rel.get("prerelease", False))
            published_tags.append((sort_key, tag_name, is_stable_tag))

        m3 = RE_SEMVER_3.match(tag_name)
        if not m3:
            continue
        triple = (int(m3.group(1)), int(m3.group(2)), int(m3.group(3)))
        if m3.group(4) is None:
            stables.append(triple)
        else:
            prereleases.append((triple, int(m3.group(4))))

    max_stable: Optional[Tuple[int, int, int]] = max(stables) if stables else None

    if max_stable is None:
        if bump == "patch":
            bumped_from_stable = floor
        elif bump == "minor":
            bumped_from_stable = (floor[0], floor[1] + 1, 0)
        else:
            bumped_from_stable = (floor[0] + 1, 0, 0)
    else:
        bumped_from_stable = max(bump_triple(max_stable, bump), floor)

    active_pre_bases = [
        base
        for base, _ in prereleases
        if base >= floor and (max_stable is None or base > max_stable)
    ]
    active_pre_base: Optional[Tuple[int, int, int]] = (
        max(active_pre_bases) if active_pre_bases else None
    )

    if active_pre_base is not None:
        target_base = max(bumped_from_stable, active_pre_base)
    else:
        target_base = bumped_from_stable

    major, minor, patch = target_base
    if release_type == "pre-release":
        existing_pres = [n for base, n in prereleases if base == target_base]
        pre_num = (max(existing_pres) + 1) if existing_pres else 1
        while f"v{major}.{minor}.{patch}-pre.{pre_num}" in tag_set:
            if warn_stream is not None:
                print(
                    f"::warning::Tag v{major}.{minor}.{patch}-pre.{pre_num} already exists "
                    "on origin without a matching Release; advancing pre-release number.",
                    file=warn_stream,
                )
            pre_num += 1
            if pre_num > MAX_PRE:
                raise ValueError(
                    f"Cannot find unused pre-release tag for v{major}.{minor}.{patch} "
                    f"(exceeded pre.{MAX_PRE})"
                )
        version_name = f"{major}.{minor}.{patch}-pre.{pre_num}"
        version_code = compute_version_code(major, minor, patch, pre_num)
        new_sort_key = (major, minor, patch, 0, pre_num)
        is_prerelease = True
        final_pre: Optional[int] = pre_num
    else:
        while f"v{major}.{minor}.{patch}" in tag_set:
            if warn_stream is not None:
                print(
                    f"::warning::Tag v{major}.{minor}.{patch} already exists on origin "
                    "without a matching Release; advancing patch version.",
                    file=warn_stream,
                )
            patch += 1
            if patch > MAX_PATCH:
                raise ValueError(
                    f"Cannot find unused stable tag for v{major}.{minor}.* "
                    f"(exceeded patch {MAX_PATCH})"
                )
        version_name = f"{major}.{minor}.{patch}"
        version_code = compute_version_code(major, minor, patch, None)
        new_sort_key = (major, minor, patch, 1, 0)
        is_prerelease = False
        final_pre = None

    tag = f"v{version_name}"

    # 选择变更日志对比基线标签：
    # - 正式版相对上一正式版（汇总整个迭代周期变更，含预发布期提交）
    # - 预发布相对最近一次任意发布（展示本次相对上一测试包的增量改动）
    older_all = [item for item in published_tags if item[0] < new_sort_key]
    prev_tag = ""
    if older_all:
        if not is_prerelease:
            older_stables = [item for item in older_all if item[2]]
            candidates = older_stables if older_stables else older_all
        else:
            candidates = older_all
        prev_tag = max(candidates, key=lambda item: item[0])[1]

    return ComputedVersion(
        tag=tag,
        version_name=version_name,
        version_code=version_code,
        is_prerelease=is_prerelease,
        prev_tag=prev_tag,
        major=major,
        minor=minor,
        patch=patch,
        pre_num=final_pre,
    )


def _run_self_tests() -> None:
    def rel(tag: str, prerelease: Optional[bool] = None, draft: bool = False) -> dict[str, Any]:
        if prerelease is None:
            prerelease = "-pre." in tag
        return {"tag_name": tag, "prerelease": prerelease, "draft": draft}

    legacy_tags = ["v1.0", "v1.1", "v1.6", "v1.6beta", "v1.7beta", "v1.8.0"]

    # 1. 初始状态（仅存在 v1.1 Release + 上游遗留标签）
    r0 = [rel("v1.1", prerelease=False)]
    v = compute_next_version(r0, legacy_tags, "pre-release", "patch")
    assert v.tag == "v1.1.2-pre.1" and v.version_code == 10100201 and v.prev_tag == "v1.1", v

    v = compute_next_version(r0, legacy_tags, "release", "patch")
    assert v.tag == "v1.1.2" and v.version_code == 10100299 and v.prev_tag == "v1.1", v

    v = compute_next_version(r0, legacy_tags, "pre-release", "minor")
    assert v.tag == "v1.2.0-pre.1" and v.version_code == 10200001 and v.prev_tag == "v1.1", v

    v = compute_next_version(r0, legacy_tags, "release", "major")
    assert v.tag == "v2.0.0" and v.version_code == 20000099 and v.prev_tag == "v1.1", v

    # 2. 预发布递增 & 转正式版
    r1 = r0 + [rel("v1.1.2-pre.1")]
    v = compute_next_version(r1, legacy_tags + ["v1.1.2-pre.1"], "pre-release", "patch")
    assert v.tag == "v1.1.2-pre.2" and v.version_code == 10100202 and v.prev_tag == "v1.1.2-pre.1", v

    v = compute_next_version(r1, legacy_tags + ["v1.1.2-pre.1"], "release", "patch")
    assert v.tag == "v1.1.2" and v.version_code == 10100299 and v.prev_tag == "v1.1", v

    # 3. 正式版 v1.1.2 发布后进入 v1.1.3-pre.1
    r2 = r1 + [rel("v1.1.2-pre.2"), rel("v1.1.2", prerelease=False)]
    tags2 = legacy_tags + ["v1.1.2-pre.1", "v1.1.2-pre.2", "v1.1.2"]
    v = compute_next_version(r2, tags2, "pre-release", "patch")
    assert v.tag == "v1.1.3-pre.1" and v.version_code == 10100301 and v.prev_tag == "v1.1.2", v

    v = compute_next_version(r2, tags2, "release", "patch")
    assert v.tag == "v1.1.3" and v.version_code == 10100399 and v.prev_tag == "v1.1.2", v

    # 4. 中途切 minor：1.1.2 后建 1.2.0-pre.1，再按默认 patch 应留在 1.2.0 系列
    r3 = r2 + [rel("v1.2.0-pre.1")]
    tags3 = tags2 + ["v1.2.0-pre.1"]
    v = compute_next_version(r3, tags3, "pre-release", "patch")
    assert v.tag == "v1.2.0-pre.2" and v.version_code == 10200002 and v.prev_tag == "v1.2.0-pre.1", v

    v = compute_next_version(r3, tags3, "release", "patch")
    assert v.tag == "v1.2.0" and v.version_code == 10200099 and v.prev_tag == "v1.1.2", v

    # 5. 忽略草稿 Release
    r_draft = r1 + [rel("v1.1.2-pre.9", draft=True), rel("v1.1.2", prerelease=False, draft=True)]
    v = compute_next_version(r_draft, legacy_tags + ["v1.1.2-pre.1"], "pre-release", "patch")
    assert v.tag == "v1.1.2-pre.2", v

    # 6. 孤立标签防碰撞（Release 被删除但 git 标签残留）
    v = compute_next_version(
        r1,
        legacy_tags + ["v1.1.2-pre.1", "v1.1.2-pre.2"],
        "pre-release",
        "patch",
    )
    assert v.tag == "v1.1.2-pre.3" and v.version_code == 10100203, v

    v = compute_next_version(
        r1,
        legacy_tags + ["v1.1.2-pre.1", "v1.1.2"],
        "release",
        "patch",
    )
    assert v.tag == "v1.1.3" and v.version_code == 10100399, v

    # 7. 分页 JSON 展平兼容
    assert len(flatten_releases([[rel("v1.1")], [rel("v1.1.2-pre.1")]])) == 2
    assert len(flatten_releases([[]])) == 0
    assert len(flatten_releases([rel("v1.1")])) == 1

    # 8. versionCode 严格单调递增校验
    seq = [
        compute_version_code(1, 1, 2, 1),
        compute_version_code(1, 1, 2, 2),
        compute_version_code(1, 1, 2, 98),
        compute_version_code(1, 1, 2, None),
        compute_version_code(1, 1, 3, 1),
        compute_version_code(1, 1, 999, None),
        compute_version_code(1, 2, 0, 1),
        compute_version_code(2, 0, 0, 1),
    ]
    assert seq == sorted(seq) and len(set(seq)) == len(seq), seq

    print("All next-version.py self-tests passed.")


def main() -> int:
    parser = argparse.ArgumentParser(description="Compute next SemVer version for FurFlix CI.")
    parser.add_argument(
        "--release-type",
        choices=("pre-release", "release"),
        default="pre-release",
    )
    parser.add_argument(
        "--bump",
        choices=("patch", "minor", "major"),
        default="patch",
    )
    parser.add_argument("--floor", default="1.1.2")
    parser.add_argument("--releases-json", help="Path to GitHub Releases JSON file")
    parser.add_argument("--tags-file", help="Path to newline-separated existing git tags")
    parser.add_argument("--github-output", help="Path to GITHUB_OUTPUT file")
    parser.add_argument("--format", choices=("kv", "json"), default="kv")
    parser.add_argument("--self-test", action="store_true", help="Run built-in unit tests")
    args = parser.parse_args()

    if args.self_test:
        _run_self_tests()
        return 0

    floor = parse_floor(args.floor)

    releases: list[dict[str, Any]] = []
    if args.releases_json:
        with open(args.releases_json, "r", encoding="utf-8") as fh:
            content = fh.read().strip()
            if content:
                releases = flatten_releases(json.loads(content))

    existing_tags: list[str] = []
    if args.tags_file:
        with open(args.tags_file, "r", encoding="utf-8") as fh:
            existing_tags = [line.strip() for line in fh if line.strip()]

    result = compute_next_version(
        releases=releases,
        existing_tags=existing_tags,
        release_type=args.release_type,
        bump=args.bump,
        floor=floor,
        warn_stream=sys.stderr,
    )

    data = {
        "tag": result.tag,
        "version_name": result.version_name,
        "version_code": str(result.version_code),
        "is_prerelease": "true" if result.is_prerelease else "false",
        "prev_tag": result.prev_tag,
    }

    if args.github_output:
        with open(args.github_output, "a", encoding="utf-8") as out:
            for key, value in data.items():
                out.write(f"{key}={value}\n")

    if args.format == "json":
        print(json.dumps(data, ensure_ascii=False, indent=2))
    else:
        for key, value in data.items():
            print(f"{key}={value}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
