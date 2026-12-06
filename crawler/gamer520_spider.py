#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
520 游戏库（gamer520.com）网盘链接爬虫
=====================================

一个 Excel 文件就是全部数据 + 全部进度：
    output\\520游戏库.xlsx

每次运行：
  1. 先读这个文件，把「详情页」列里已有的游戏记下来；
  2. 只爬文件里没有的游戏（已有的不发请求，直接跳过）；
  3. 新抓到的追加进同一个文件，按发布日期倒序重排、重新编号。
失败的行下次会自动重试；想强制刷新已有条目加 --refresh。

单条抓取链路（和安卓版「520 游戏库」同一套站点逻辑，但改成纯 HTML 解析）：

    分类列表页  /pcplay/page/2
        └─ 文章页  /125980.html              ← 游戏名、发布日期、文件密码
             └─ /go?post_id=125980           ← 只有一行 JS 跳转
                  └─ 520.gamers520.com/42423.html
                         ← 百度 / 夸克 / 迅雷 / 其他 网盘直链、提取码、解压密码

二维码页有三种存链接的方式，全覆盖：
  A. 卡片式：<img src="api.qrserver.com/…&data=<URL 编码的网盘链接>">
  B. 插件式：<input id="wpkqcg_…_content" value="<网盘链接>">
  C. 正文直链：<a href="https://pan.xunlei.com/…">、GOFILE盘下载=…
少数分类（如“金手指”）的 /go 直接跳网盘，不经过二维码页，也能处理。

用法：
    python gamer520_spider.py                    # 交互式：选分类 → 填页数
    python gamer520_spider.py --cat pcplay -p 3  # 命令行
    python gamer520_spider.py --list-cats        # 只看分类
    python selftest.py                           # 离线自检（不联网）
"""

from __future__ import annotations

import argparse
import html as html_lib
import json
import random
import re
import sys
import threading
import time
import urllib.parse
from datetime import datetime
from pathlib import Path

try:
    import requests
except ImportError:  # pragma: no cover
    sys.exit("缺少依赖：pip install requests openpyxl")

try:
    from openpyxl import Workbook, load_workbook
    from openpyxl.styles import Alignment, Border, Font, PatternFill, Side
    from openpyxl.utils import get_column_letter
except ImportError:  # pragma: no cover
    sys.exit("缺少依赖：pip install openpyxl")

BASE = "https://www.gamer520.com"
UA = ("Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
      "(KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36")

ROOT = Path(__file__).resolve().parent
OUT_DIR = ROOT / "output"
DEFAULT_LIB = OUT_DIR / "520游戏库.xlsx"     # 唯一的数据文件

DELAY = 2.0           # 每个线程两次请求之间的间隔（秒）
TIMEOUT = 25
RETRIES = 3

STOP = threading.Event()      # 触发限流保护时置位，优雅收尾
_block_streak = 0
_block_lock = threading.Lock()
BLOCK_LIMIT = 6               # 连续被限流这么多次就收工
COOLDOWN = 20.0               # 连接被掐断后的冷却秒数（逐次递增）
SAVE_EVERY = 20               # 每抓到这么多条就落盘一次

# ---------------------------------------------------------------- 网盘识别

PROVIDERS = [
    ("baidu", "百度网盘", ("pan.baidu.com", "yun.baidu.com", "eyun.baidu.com")),
    ("quark", "夸克网盘", ("pan.quark.cn",)),
    ("xunlei", "迅雷网盘", ("pan.xunlei.com",)),
    ("aliyun", "阿里云盘", ("aliyundrive.com", "alipan.com")),
    ("115", "115网盘", ("115.com", "115cdn.com", "anxia.com")),
    ("123pan", "123云盘", ("123pan.com", "123684.com", "123865.com", "123912.com")),
    ("uc", "UC网盘", ("drive.uc.cn",)),
    ("139", "移动云盘", ("caiyun.139.com",)),
    ("189", "天翼云盘", ("cloud.189.cn",)),
    ("gofile", "GoFile", ("gofile.io",)),
    ("pikpak", "PikPak", ("mypikpak.com", "pikpak.me")),
    ("lanzou", "蓝奏云", ("lanzou.com", "lanzoui.com", "lanzoux.com", "lanzouw.com")),
]

LABELS = {key: label for key, label, _ in PROVIDERS}
HOST_MAP = {}
for _key, _label, _hosts in PROVIDERS:
    for _h in _hosts:
        HOST_MAP[_h] = (_key, _label)


def classify(url: str):
    """返回 (key, 中文名)；不认识的网盘返回 (None, 域名)。"""
    try:
        host = urllib.parse.urlsplit(url).netloc.lower()
    except Exception:
        return None, ""
    host = host.split(":")[0]
    for h, meta in HOST_MAP.items():
        if host == h or host.endswith("." + h):
            return meta[0], meta[1]
    return None, host


# ---------------------------------------------------------------- HTTP

_thread = threading.local()


class HttpError(RuntimeError):
    pass


def _session() -> requests.Session:
    s = getattr(_thread, "s", None)
    if s is None:
        s = requests.Session()
        s.headers.update({
            "User-Agent": UA,
            "Accept-Language": "zh-CN,zh;q=0.9",
            "Accept": "text/html,application/xhtml+xml,*/*;q=0.8",
        })
        _thread.s = s
        _thread.last = 0.0
    return s


def http_get(url: str, referer: str | None = None, allow_404: bool = False) -> str:
    """带节流、重试、限流保护的 GET，返回响应文本（UTF-8）。"""
    global _block_streak

    if STOP.is_set():
        raise HttpError("已停止")

    sess = _session()
    gap = DELAY - (time.time() - getattr(_thread, "last", 0.0))
    if gap > 0:
        time.sleep(gap + random.uniform(0, 0.25))

    last_err = None
    for attempt in range(1, RETRIES + 1):
        headers = {"Referer": referer} if referer else None
        try:
            r = sess.get(url, headers=headers, timeout=TIMEOUT)
            _thread.last = time.time()

            if r.status_code == 200:
                with _block_lock:
                    _block_streak = 0
                if not r.encoding or r.encoding.lower() == "iso-8859-1":
                    r.encoding = "utf-8"
                return r.text
            if r.status_code == 404 and allow_404:
                return ""

            last_err = f"HTTP {r.status_code}"
            if r.status_code in (403, 429, 503):
                with _block_lock:
                    _block_streak += 1
                    streak = _block_streak
                    if DELAY < 10.0:
                        globals()["DELAY"] = min(DELAY * 1.5, 10.0)
                        print(f"[限流] 站点返回 {r.status_code}，自动放慢到 "
                              f"{DELAY:.1f}s/请求", flush=True)
                if streak >= BLOCK_LIMIT:
                    STOP.set()
                    raise HttpError("连续被限流，已停止（加大 --delay 后重跑，已抓的都在 Excel 里）")
                time.sleep(2.0 * attempt + random.uniform(0, 1))
                continue

            time.sleep(0.8 * attempt)
        except requests.RequestException as exc:
            _thread.last = time.time()
            last_err = f"{type(exc).__name__}: {exc}"
            if isinstance(exc, (requests.ConnectionError, requests.Timeout)):
                with _block_lock:
                    _block_streak += 1
                    streak = _block_streak
                if streak >= BLOCK_LIMIT:
                    STOP.set()
                    raise HttpError("连接被持续拒绝，疑似触发站点限流，已停止；"
                                    "等 10 分钟并降低 --workers / 加大 --delay 后重跑即可续爬")
                time.sleep(COOLDOWN * attempt + random.uniform(0, 2))
                continue
            time.sleep(1.2 * attempt)

    raise HttpError(f"{url} -> {last_err}")


# ---------------------------------------------------------------- 文本工具

_SCRIPT_RE = re.compile(r"<script\b.*?</script>", re.S | re.I)
_STYLE_RE = re.compile(r"<style\b.*?</style>", re.S | re.I)
_COMMENT_RE = re.compile(r"<!--.*?-->", re.S)
_TAG_RE = re.compile(r"<[^>]+>")


def strip_tags(text: str) -> str:
    text = _SCRIPT_RE.sub(" ", text)
    text = _STYLE_RE.sub(" ", text)
    text = _TAG_RE.sub(" ", text)
    text = html_lib.unescape(text)
    return re.sub(r"\s+", " ", text).strip()


def clean_html(page: str) -> str:
    page = _SCRIPT_RE.sub(" ", page)
    page = _STYLE_RE.sub(" ", page)
    page = _COMMENT_RE.sub(" ", page)
    return page


def norm_url(u: str) -> str:
    u = html_lib.unescape(u).strip().strip("\"'")
    return u.rstrip(".,;:!?，。；：！？、）)】]")


def dedupe(urls):
    seen, out = set(), []
    for u in urls:
        key = u.rstrip("/")
        if key and key not in seen:
            seen.add(key)
            out.append(u)
    return out


# ---------------------------------------------------------------- 站点解析

MENU_RE = re.compile(
    r'<li[^>]*class="[^"]*menu-item-object-category[^"]*"[^>]*>\s*'
    r'<a[^>]+href="([^"]+)"[^>]*>(.*?)</a>', re.S)

ART_RE = re.compile(r'<article id="post-(\d+)"[^>]*>(.*?)</article>', re.S)
TITLE_RE = re.compile(r'<h2 class="entry-title"><a href="([^"]+)"[^>]*>(.*?)</a>', re.S)
TIME_RE = re.compile(r'<time datetime="([^"]+)"')
CAT_RE = re.compile(r'rel="category"[^>]*>(.*?)</a>', re.S)


def discover_categories() -> list[dict]:
    """首页导航 + 板块标题里的分类，返回 [{slug,name,url}]（按出现顺序去重）。"""
    page = http_get(BASE + "/")
    cats, seen = [], set()

    def add(url: str, name: str):
        name = strip_tags(name).lstrip("| ").strip()
        if not name or not url.startswith(BASE):
            return
        path = urllib.parse.urlsplit(url).path.strip("/")
        if not path or "/" in path or path in seen:
            return
        seen.add(path)
        cats.append({"slug": path, "name": name, "url": url})

    for m in MENU_RE.finditer(page):
        add(html_lib.unescape(m.group(1)), m.group(2))
    for m in re.finditer(r'<h3 class="section-title">(.*?)</h3>', page, re.S):
        am = re.search(r'<a[^>]+href="([^"]+)"[^>]*>(.*?)</a>', m.group(1), re.S)
        if am:
            add(html_lib.unescape(am.group(1)), am.group(2))
    return cats


def total_pages(cat_url: str) -> int:
    page = http_get(cat_url)
    nums = [int(n) for n in re.findall(r"/page/(\d+)", page)]
    return max(nums) if nums else 1


def parse_list(page: str) -> list[dict]:
    """列表页 → 文章列表。"""
    items = []
    for m in ART_RE.finditer(page):
        post_id, block = m.group(1), m.group(2)
        tm = TITLE_RE.search(block)
        if not tm:
            continue
        dm = TIME_RE.search(block)
        items.append({
            "post_id": post_id,
            "post_url": html_lib.unescape(tm.group(1)),
            "title": strip_tags(tm.group(2)),
            "date": dm.group(1)[:10] if dm else "",
            "cats": "/".join(dict.fromkeys(
                c for c in (strip_tags(x) for x in CAT_RE.findall(block)) if c)),
        })
    return items


def split_title(title: str):
    """'重生2 我独自逆袭|豪华中文|Build.26|解压即撸|' → (名称, 版本说明)"""
    parts = [p.strip() for p in title.split("|") if p.strip()]
    if not parts:
        return title.strip(), ""
    return parts[0], " | ".join(parts[1:])


def parse_post(page: str) -> dict:
    """文章页 → 下载入口、文件密码、价格。"""
    out = {"go_url": "", "file_pwd": "", "price": ""}
    m = re.search(r'href="([^"]*?/go\?post_id=\d+)"', page)
    if m:
        out["go_url"] = html_lib.unescape(m.group(1))
    m = re.search(r'id="refurl"[^>]*>([^<]+)<', page)
    if m:
        out["file_pwd"] = m.group(1).strip()
    m = re.search(r'<span class="price">([^<]*)</span>', page)
    if m:
        out["price"] = m.group(1).strip()
    return out


def parse_go(page: str) -> str:
    """跳转页 → 目标地址（可能是二维码页，也可能直接就是网盘）。"""
    for pat in (r"window\.location(?:\.href)?\s*=\s*['\"]([^'\"]+)['\"]",
                r'http-equiv=["\']refresh["\'][^>]*url=([^"\'>\s]+)'):
        m = re.search(pat, page, re.I)
        if m:
            return html_lib.unescape(m.group(1))
    return ""


CARD_SPLIT_RE = re.compile(r'(?=<div class="bdp-card)')
IMG_SRC_RE = re.compile(r'<img[^>]+src="([^"]+)"', re.I)
DATA_PARAM_RE = re.compile(r"[?&]data=([^&\s\"']+)")
WPKQCG_RE = re.compile(r'id="wpkqcg_[0-9a-f]+_content"\s+value="([^"]*)"', re.I)
CODE_RE = re.compile(r"提取码\s*[:：]?\s*(?:<[^>]+>\s*)*([A-Za-z0-9]{2,10})")
UNZIP_RE = re.compile(r"解压密码\s*[:：]\s*([^\s<|]+)")
URL_RE = re.compile(r"https?://[^\s\"'<>()\\]+")


def parse_qr_page(page: str) -> dict:
    """二维码页 → {links, codes, unzip, unknown}。只看正文，侧栏推广不算。"""
    doc = clean_html(page)
    i, j = doc.find("<article"), doc.find("</article>")
    body = html_lib.unescape(doc[i:j] if 0 <= i < j else doc)

    links: dict[str, list[str]] = {}
    codes: dict[str, str] = {}
    unknown: list[str] = []

    def add(url: str, key: str | None = None):
        url = norm_url(url)
        if not url.startswith("http"):
            return
        k, _host = classify(url)
        k = k or key
        if k:
            links.setdefault(k, []).append(url)
        else:
            unknown.append(url)

    # ---- A. 卡片式：每张 bdp-card 自带标题、二维码、提取码
    for card in CARD_SPLIT_RE.split(body)[1:]:
        seg = card[:2000]
        tm = re.search(r'bdp-card-title">(.*?)</div>', seg, re.S)
        title = strip_tags(tm.group(1)) if tm else ""
        card_key = next((key for key, label in LABELS.items() if label in title), None)

        from_img = False
        for src in IMG_SRC_RE.findall(seg):
            m = DATA_PARAM_RE.search(src)
            if m:
                add(urllib.parse.unquote(m.group(1)), card_key)
                from_img = True
        if not from_img:
            for href in re.findall(r'href="(https?://[^"]+)"', seg):
                if classify(href)[0]:
                    add(href, card_key)

        cm = CODE_RE.search(strip_tags(seg))
        if cm and card_key:
            codes[card_key] = cm.group(1)

    # ---- B. 插件式（Kaya QR）隐藏 input
    for raw in WPKQCG_RE.findall(body):
        add(raw)

    # ---- C. 正文裸链接（迅雷链接、GOFILE、阿里云盘等常直接写出来）
    for raw in URL_RE.findall(body):
        if classify(raw)[0]:
            add(raw)
    for raw in DATA_PARAM_RE.findall(body):
        decoded = urllib.parse.unquote(raw)
        if classify(decoded)[0]:
            add(decoded)

    # ---- 卡片之外还有单独的“提取码: xxxx”（多半属于百度）
    text = strip_tags(body)
    if "baidu" in links and "baidu" not in codes:
        cm = CODE_RE.search(text)
        if cm:
            codes["baidu"] = cm.group(1)

    um = UNZIP_RE.search(text)
    for key in list(links):
        links[key] = dedupe(links[key])

    return {
        "links": links,
        "codes": codes,
        "unzip": um.group(1) if um else "",
        "unknown": dedupe(unknown),
    }


# ---------------------------------------------------------------- 单条抓取

def fetch_game(item: dict) -> dict:
    """一个游戏：文章页 → /go → 二维码页 → 结构化记录。"""
    rec = {
        "post_id": item["post_id"],
        "post_url": item["post_url"],
        "title": item["title"],
        "name": "",
        "note": "",
        "cats": item["cats"],
        "date": item["date"],
        "go_url": "",
        "qr_url": "",
        "unzip": "",
        "file_pwd": "",
        "links": {},
        "codes": {},
        "unknown": [],
        "status": "",
        "error": "",
        "fetched_at": datetime.now().strftime("%Y-%m-%d %H:%M:%S"),
    }
    rec["name"], rec["note"] = split_title(rec["title"])

    try:
        post = parse_post(http_get(rec["post_url"]))
        rec["go_url"] = post["go_url"] or f"{BASE}/go?post_id={rec['post_id']}"
        rec["file_pwd"] = post["file_pwd"]

        go_html = http_get(rec["go_url"], referer=rec["post_url"])
        target = parse_go(go_html)
        if not target:
            rec["status"] = "无跳转"
            rec["error"] = strip_tags(go_html)[:120]
            return rec

        rec["qr_url"] = target

        # 少数分类（如“金手指”）/go 直接跳网盘，没有中间二维码页
        key, _label = classify(target)
        if key:
            rec["links"] = {key: [target]}
            m = re.search(r"[?&]pwd=([A-Za-z0-9]+)", target)
            if m:
                rec["codes"] = {key: m.group(1)}
            rec["status"] = "OK"
            return rec

        data = parse_qr_page(http_get(target, referer=rec["go_url"]))
        rec["links"] = data["links"]
        rec["codes"] = data["codes"]
        rec["unzip"] = data["unzip"]
        rec["unknown"] = data["unknown"]
        rec["status"] = "OK" if data["links"] else "未找到网盘链接"

    except HttpError as exc:
        rec["status"] = "失败"
        rec["error"] = str(exc)[:200]
    except Exception as exc:  # 单条出错不影响整批
        rec["status"] = "失败"
        rec["error"] = f"{type(exc).__name__}: {exc}"[:200]
    return rec


# ---------------------------------------------------------------- Excel 库（唯一数据文件）

HEADERS = [
    ("序号", 6),
    ("游戏名称", 34),
    ("版本 / 备注", 44),
    ("分类", 18),
    ("发布日期", 12),
    ("百度网盘", 46),
    ("夸克网盘", 40),
    ("迅雷网盘", 40),
    ("其他网盘", 34),
    ("提取码 / 密码", 20),
    ("解压密码", 20),
    ("详情页", 34),
    ("二维码页", 34),
    ("抓取时间", 19),
    ("状态", 18),
]
NCOL = len(HEADERS)

# 0 序号 | 1 名称 | 2 版本 | 3 分类 | 4 日期 | 5 百度 | 6 夸克 | 7 迅雷 | 8 其他
# 9 提取码 | 10 解压 | 11 详情页 | 12 二维码页 | 13 抓取时间 | 14 状态
COL_POST = 11
COL_STATUS = 14


def links_text(rec: dict, key: str) -> str:
    return "\n".join(rec.get("links", {}).get(key, []))


def others_text(rec: dict) -> str:
    parts = []
    for key, urls in rec.get("links", {}).items():
        if key in ("baidu", "quark", "xunlei"):
            continue
        for u in urls:
            parts.append(f"{LABELS.get(key, key)}: {u}")
    for u in rec.get("unknown", []):
        parts.append(f"其他: {u}")
    return "\n".join(parts)


def codes_text(rec: dict) -> str:
    out = []
    for key, code in rec.get("codes", {}).items():
        out.append(f"{LABELS.get(key, key)} {code}")
    for key, urls in rec.get("links", {}).items():
        for u in urls:
            m = re.search(r"[?&]pwd=([A-Za-z0-9]+)", u)
            if m:
                tag = f"{LABELS.get(key, key)} {m.group(1)}"
                if tag not in out:
                    out.append(tag)
                break
    return "；".join(out)


def record_to_row(rec: dict) -> list[str]:
    """抓取结果 → 一行 15 个单元格。"""
    return [
        "",
        rec.get("name", ""),
        rec.get("note", ""),
        rec.get("cats", ""),
        rec.get("date", ""),
        links_text(rec, "baidu"),
        links_text(rec, "quark"),
        links_text(rec, "xunlei"),
        others_text(rec),
        codes_text(rec),
        rec.get("unzip", ""),
        rec.get("post_url", ""),
        rec.get("qr_url", ""),
        rec.get("fetched_at", ""),
        rec.get("status", "") + (f"：{rec['error'][:100]}" if rec.get("error") else ""),
    ]


def read_library(path: Path) -> list[list[str]]:
    """读已有 Excel；没有就返回空表。"""
    if not path.exists():
        return []
    try:
        wb = load_workbook(path, data_only=True)
    except Exception as exc:
        print(f"[警告] 读取 {path.name} 失败（{exc}），当作空文件处理")
        return []
    ws = wb["网盘链接"] if "网盘链接" in wb.sheetnames else wb.active
    rows: list[list[str]] = []
    for raw in ws.iter_rows(min_row=2, max_col=NCOL, values_only=True):
        if not raw or not any(v not in (None, "") for v in raw):
            continue
        rows.append(["" if v is None else str(v) for v in raw] +
                    [""] * (NCOL - len(raw)))
    return rows


def sort_rows(rows: list[list[str]]) -> list[list[str]]:
    def key(row):
        return (row[4] or "0000-00-00", row[13] or "")
    rows = sorted(rows, key=key, reverse=True)
    for i, row in enumerate(rows, start=1):
        row[0] = str(i)
    return rows


def write_library(rows: list[list[str]], path: Path, meta: dict):
    """整表重写（数据少，几十万行也就几秒）。"""
    rows = sort_rows(rows)
    wb = Workbook()
    ws = wb.active
    ws.title = "网盘链接"

    head_fill = PatternFill("solid", fgColor="1F1B16")
    head_font = Font(color="F3D69B", bold=True, size=11)
    thin = Side(style="thin", color="3A3225")
    border = Border(left=thin, right=thin, top=thin, bottom=thin)
    link_font = Font(color="1F6FEB", underline="single")
    bad_font = Font(color="C0392B")

    for col, (title, width) in enumerate(HEADERS, start=1):
        cell = ws.cell(row=1, column=col, value=title)
        cell.fill = head_fill
        cell.font = head_font
        cell.border = border
        cell.alignment = Alignment(horizontal="center", vertical="center")
        ws.column_dimensions[get_column_letter(col)].width = width
    ws.row_dimensions[1].height = 26

    for idx, row in enumerate(rows, start=1):
        r = idx + 1
        for col, val in enumerate(row, start=1):
            cell = ws.cell(row=r, column=col, value=val)
            cell.border = border
            cell.alignment = Alignment(vertical="top", wrap_text=col in (3, 9, 10))
            if col in (6, 7, 8, 9, 12, 13):
                m = re.search(r"https?://\S+", str(val))
                if m:
                    cell.hyperlink = m.group(0)
                    cell.font = link_font
            if col == 15 and not str(row[COL_STATUS]).startswith("OK"):
                cell.font = bad_font
        lines = max((str(v).count("\n") + 1 for v in row if v), default=1)
        if lines > 1:
            ws.row_dimensions[r].height = min(15.0 * lines, 120)

    ws.freeze_panes = "A2"
    ws.auto_filter.ref = f"A1:{get_column_letter(NCOL)}{max(len(rows) + 1, 2)}"

    info = wb.create_sheet("说明")
    info.column_dimensions["A"].width = 22
    info.column_dimensions["B"].width = 78
    lines = [
        ("本文件", path.name),
        ("游戏总数", str(len(rows))),
        ("本次分类", meta.get("category", "")),
        ("本次新增", str(meta.get("added", ""))),
        ("文件已有跳过", str(meta.get("skipped", ""))),
        ("本次失败", str(meta.get("bad", ""))),
        ("本次耗时", meta.get("elapsed", "")),
        ("更新时间", meta.get("started", "")),
        ("说明", "“详情页”列是去重依据：文件里已有的游戏不会重复抓取。"),
        ("说明", "失败的行会在下次运行时自动重试；要强制刷新已有条目用 --refresh。"),
        ("说明", "网盘链接基于站点公开页面解析，链接有效期、提取码以站点为准。"),
    ]
    for r, (k, v) in enumerate(lines, start=1):
        info.cell(row=r, column=1, value=k).font = Font(bold=True)
        info.cell(row=r, column=2, value=v).alignment = Alignment(wrap_text=True, vertical="top")

    path.parent.mkdir(parents=True, exist_ok=True)
    wb.save(path)


def scan_library(rows: list[list[str]]):
    """返回 (已有详情页集合, 其中失败可重试的集合)。"""
    known, retryable = set(), set()
    for row in rows:
        url = row[COL_POST].strip()
        if not url:
            continue
        if row[COL_STATUS].startswith("失败"):
            retryable.add(url)      # 上次没抓到内容，下次重试
        else:
            known.add(url)
    return known, retryable


# ---------------------------------------------------------------- 交互 / 主流程

def fmt_dur(sec: float) -> str:
    sec = int(sec)
    if sec < 60:
        return f"{sec} 秒"
    m, s = divmod(sec, 60)
    if m < 60:
        return f"{m} 分 {s} 秒"
    h, m = divmod(m, 60)
    return f"{h} 小时 {m} 分"


def ask_int(prompt: str, lo: int, hi: int, default: int) -> int:
    while True:
        raw = input(prompt).strip()
        if not raw:
            return default
        if raw.isdigit() and lo <= int(raw) <= hi:
            return int(raw)
        print(f"  请输入 {lo} ~ {hi} 之间的数字")


def interactive(cats: list[dict], lib_path: Path):
    print("\n== 520 游戏库 · 网盘链接爬虫 ==\n")
    if lib_path.exists():
        print(f"数据文件：{lib_path}（已存在，里面的游戏不会重复爬）")
    else:
        print(f"数据文件：{lib_path}（新建）")
    print("\n可选分类：")
    for i, c in enumerate(cats, start=1):
        print(f"  {i:2d}. {c['name']:<18s} /{c['slug']}")
    print("   0. 自己输入分类地址")
    while True:
        raw = input("\n请输入分类编号: ").strip()
        if raw.isdigit() and 0 <= int(raw) <= len(cats):
            break
        print("  编号不对，再试一次")

    if raw == "0":
        url = input("分类地址（如 https://www.gamer520.com/pcplay）: ").strip()
        slug = urllib.parse.urlsplit(url).path.strip("/").split("/")[0] or "custom"
        cat = {"slug": slug, "name": slug, "url": url.rstrip("/")}
    else:
        cat = cats[int(raw) - 1]

    print(f"\n正在读取 {cat['name']} 的总页数 …")
    try:
        pages_total = total_pages(cat["url"])
    except Exception as exc:
        print(f"  读取失败：{exc}")
        pages_total = 1
    print(f"  共 {pages_total} 页，每页约 20 个游戏（约 {pages_total * 20} 个）")

    pages = ask_int(f"要从第 1 页开始爬几页（1 ~ {pages_total}，回车=1）: ",
                    1, pages_total, 1)
    workers = ask_int("并发线程数（1 ~ 4，回车=2）: ", 1, 4, 2)
    raw_delay = input("每个线程请求间隔秒数（回车=2.0，站点限流严就调大）: ").strip()
    try:
        delay = max(0.2, float(raw_delay)) if raw_delay else 2.0
    except ValueError:
        delay = 2.0
    return cat, pages, workers, delay


def run(cat: dict, pages: int, workers: int, delay: float, args) -> Path:
    global DELAY
    DELAY = delay

    lib_path = Path(args.out) if args.out else DEFAULT_LIB
    start_page = max(1, getattr(args, "start", 1) or 1)
    end_page = start_page + pages - 1

    started = datetime.now()
    print(f"\n分类：{cat['name']}（{cat['url']}）")
    print(f"页码：{start_page} ~ {end_page}    线程：{workers}    间隔：{delay}s")
    print(f"数据文件：{lib_path}")

    # ---- 1. 先读文件，搞清楚哪些已经有了
    rows = read_library(lib_path)
    known, retryable = scan_library(rows)
    print(f"文件里已有 {len(rows)} 条（{len(known)} 条不用再爬"
          + (f"，{len(retryable)} 条上次失败会重试" if retryable else "") + "）\n")

    if args.refresh:
        known.clear()
        print("--refresh：忽略文件里的记录，全部重抓并原地更新\n")

    # ---- 2. 列表页 → 只留下文件里没有的
    todo: list[dict] = []
    seen_ids = set()
    skipped = 0
    for p in range(start_page, end_page + 1):
        url = cat["url"] if p == 1 else f"{cat['url']}/page/{p}"
        try:
            items = parse_list(http_get(url))
        except Exception as exc:
            print(f"[列表] 第 {p} 页读取失败：{exc}")
            if STOP.is_set():
                break
            continue
        fresh = [it for it in items
                 if it["post_id"] not in seen_ids
                 and (it["post_url"] not in known)]
        skipped += sum(1 for it in items if it["post_url"] in known)
        seen_ids.update(it["post_id"] for it in items)
        todo.extend(fresh)
        print(f"[列表] 第 {p} 页 → {len(items)} 条（需要抓 {len(fresh)}）", flush=True)

    if args.limit:
        todo = todo[: args.limit]

    if not todo:
        print("\n这个分类这几页里的游戏，文件里都已经有了，无需抓取。")
        if not lib_path.exists():
            write_library(rows, lib_path, {"skipped": skipped})
        print(f"数据文件：{lib_path}")
        return lib_path

    # ---- 3. 抓新增
    by_url = {row[COL_POST].strip(): row for row in rows if row[COL_POST].strip()}
    new_rows: list[list[str]] = []
    prov_counts: dict[str, int] = {}
    ok = 0
    bad = 0
    t0 = time.time()
    done = 0
    lock = threading.Lock()

    def work(item):
        if STOP.is_set():
            return None
        return fetch_game(item)

    def flush(final=False):
        write_library(list(by_url.values()), lib_path, {
            "category": f"{cat['name']}（{cat['url']}）",
            "added": len(new_rows),
            "skipped": skipped,
            "bad": bad,
            "elapsed": fmt_dur(time.time() - t0),
            "started": started.strftime("%Y-%m-%d %H:%M:%S"),
        })

    def on_result(rec):
        nonlocal done, ok, bad
        done += 1
        row = record_to_row(rec)
        by_url[rec["post_url"]] = row
        new_rows.append(row)
        if rec["status"] == "OK":
            ok += 1
        else:
            bad += 1
        for k, urls in rec.get("links", {}).items():
            if urls:
                prov_counts[k] = prov_counts.get(k, 0) + 1

        brief = " ".join(f"{LABELS.get(k, k)}×{len(v)}"
                         for k, v in rec.get("links", {}).items() if v)
        brief = brief or rec.get("status", "")
        eta = (time.time() - t0) / done * (len(todo) - done)
        print(f"[{done:>3}/{len(todo)}] {rec['name'][:26]:<26s} {brief[:38]:<38s} "
              f"剩 {fmt_dur(eta)}", flush=True)

        if done % SAVE_EVERY == 0:      # 定期落盘，中途挂了也不白跑
            flush()

    missed = 0
    try:
        from concurrent.futures import ThreadPoolExecutor, as_completed
        with ThreadPoolExecutor(max_workers=workers) as pool:
            futures = [pool.submit(work, it) for it in todo]
            for fut in as_completed(futures):
                try:
                    rec = fut.result()
                except Exception as exc:
                    print(f"[错误] {exc}")
                    continue
                if rec is None:
                    missed += 1
                    continue
                on_result(rec)
    except KeyboardInterrupt:
        print("\n已中断，正在把已抓到的写回文件 …")

    if STOP.is_set():
        print(f"\n[限流保护] 已停止，剩余约 {missed} 条未抓；已抓的都已写入文件。")

    flush(final=True)

    total = len(by_url)
    print("\n" + "=" * 62)
    print(f"本次新增 {len(new_rows)} 条（成功 {ok}，失败/无链接 {bad}），"
          f"跳过文件已有 {skipped} 条")
    for key, label, _ in PROVIDERS:
        n = prov_counts.get(key, 0)
        if n:
            print(f"  {label:<8s} {n} 个")
    print(f"文件累计 {total} 条")
    print(f"数据文件：{lib_path}")
    print("=" * 62)
    return lib_path


def main():
    ap = argparse.ArgumentParser(
        description="520 游戏库网盘链接爬虫（gamer520.com）",
        formatter_class=argparse.RawDescriptionHelpFormatter,
        epilog="例：python gamer520_spider.py --cat pcplay -p 5")
    ap.add_argument("--cat", help="分类 slug 或编号，如 pcplay / gameswitch / 3ajuzuo")
    ap.add_argument("-p", "--pages", type=int, default=0, help="爬多少页（默认 1）")
    ap.add_argument("-s", "--start", type=int, default=1, help="从第几页开始（默认 1）")
    ap.add_argument("--workers", type=int, default=2,
                    help="并发线程数（默认 2，站点限流较严，别开太大）")
    ap.add_argument("--delay", type=float, default=2.0,
                    help="每线程请求间隔秒数（默认 2.0）")
    ap.add_argument("--out", help=f"数据文件路径（默认 {DEFAULT_LIB.name}）")
    ap.add_argument("--limit", type=int, default=0, help="只抓前 N 个新游戏（调试用）")
    ap.add_argument("--refresh", action="store_true",
                    help="忽略文件里的记录，重抓并原地更新")
    ap.add_argument("--list-cats", action="store_true", help="只列出分类")
    args = ap.parse_args()

    try:
        if not sys.stdout.isatty():
            sys.stdout.reconfigure(encoding="utf-8", errors="replace")
    except Exception:
        pass

    print("读取站点分类 …")
    try:
        cats = discover_categories()
    except Exception as exc:
        sys.exit(f"读取首页失败：{exc}")
    if not cats:
        sys.exit("没有解析到分类，站点结构可能变了。")

    if args.list_cats:
        for i, c in enumerate(cats, start=1):
            print(f"{i:2d}. {c['name']:<18s} /{c['slug']}")
        return

    lib_path = Path(args.out) if args.out else DEFAULT_LIB

    if args.cat:
        key = args.cat.strip().lstrip("/")
        cat = None
        if key.isdigit() and 1 <= int(key) <= len(cats):
            cat = cats[int(key) - 1]
        else:
            cat = next((c for c in cats if c["slug"] == key or c["name"] == args.cat), None)
        if cat is None:
            cat = {"slug": key, "name": key, "url": f"{BASE}/{key}"}

        pages = max(1, args.pages or 1)
        if not args.pages:
            try:
                print(f"（{cat['name']} 共 {total_pages(cat['url'])} 页，本次只抓 1 页，"
                      f"可用 -p 指定）")
            except Exception:
                pass
        run(cat, pages, max(1, min(args.workers, 8)), max(0.2, args.delay), args)
    else:
        cat, pages, workers, delay = interactive(cats, lib_path)
        run(cat, pages, workers, delay, args)


if __name__ == "__main__":
    try:
        main()
    except KeyboardInterrupt:
        print("\n已取消")
