#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
离线自检：拿真实页面片段跑一遍解析器，不需要联网。
    python selftest.py
片段取自 gamer520.com 实际页面（2026-11 抓取），站改版后这里最先失败。
"""

import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import gamer520_spider as g

g.DELAY = 0

PASS, FAIL = 0, 0


def check(name, cond, detail=""):
    global PASS, FAIL
    if cond:
        PASS += 1
        print(f"PASS  {name}" + (f"  ->  {detail}" if detail else ""))
    else:
        FAIL += 1
        print(f"FAIL  {name}  ->  {detail}")


# ---------------------------------------------------------------- 片段

LIST_HTML = """
<article id="post-125980" class="post post-list post-125980 type-post status-publish">
  <div class="entry-media"><div class="placeholder"><a href="https://www.gamer520.com/125980.html">
    <img class="lazyload" data-src="https://x/y.jpg" alt="集合啦! 动物森友会|豪华中文|V3.0.3-4K240帧+全DLC|"></a></div></div>
  <div class="entry-wrapper"><header class="entry-header"><div class="entry-meta">
    <span class="meta-category"><a href="https://www.gamer520.com/pcplay" rel="category">PC PLAY</a></span>
  </div>
  <h2 class="entry-title"><a href="https://www.gamer520.com/125980.html" title="集合啦! 动物森友会|豪华中文|V3.0.3-4K240帧+全DLC|" rel="bookmark">集合啦! 动物森友会|豪华中文|V3.0.3-4K240帧+全DLC|</a></h2></header>
  <div class="entry-footer"><ul class="post-meta-box"><li class="meta-date">
    <time datetime="2026-11-15T08:09:30+08:00"><i></i> 2 小时前</time></li></ul></div></div>
</article>
"""

# 卡片式：链接藏在 api.qrserver.com 的 data= 参数里（&#038; 是 HTML 实体）
QR_CARD_HTML = """
<article class="article-content"><div class="entry-content u-text-format">
<div class="bdp-container"><div class="bdp-header"><h3>| 愿热爱不被辜负 | GAMER520 | 解压密码:laoquzhang.com |</h3></div>
<div class="bdp-grid">
 <div class="bdp-card bdp-baidu"><div class="bdp-card-title">百度网盘扫码</div>
   <div class="bdp-qrcode-box"><img src="https://api.qrserver.com/v1/create-qr-code/?size=150x150&#038;data=https%3A%2F%2Fpan.baidu.com%2Fs%2F1RiEdoriDSzb1idnNlYR2GQ%3Fpwd%3Dwpn4" alt="百度网盘二维码" /></div>
   <div class="bdp-pwd-box">提取码: <strong>wpn4</strong></div></div>
 <div class="bdp-card bdp-quark"><div class="bdp-card-title">夸克网盘扫码</div>
   <div class="bdp-qrcode-box"><img src="https://api.qrserver.com/v1/create-qr-code/?size=150x150&#038;data=https%3A%2F%2Fpan.quark.cn%2Fs%2Fdff2a5a094c6" alt="夸克网盘二维码" /></div>
   <div class="bdp-pwd-box">手机夸克App扫码</div></div>
 <div class="bdp-card bdp-xunlei"><div class="bdp-card-title">迅雷网盘扫码</div>
   <div class="bdp-qrcode-box"><img src="https://api.qrserver.com/v1/create-qr-code/?size=150x150&#038;data=https%3A%2F%2Fpan.xunlei.com%2Fs%2FVP6OIQey518tg-II5HwUcgS8A1%3Fpwd%3Dpajf" alt="迅雷网盘二维码" /></div>
   <div class="bdp-pwd-box">手机迅雷App扫码</div></div>
</div></div></div></article>
"""

# 插件式（Kaya QR）：链接在隐藏 input 的 value 里，正文另有迅雷/GoFile 裸链接
QR_PLUGIN_HTML = """
<article class="article-content"><div class="entry-content u-text-format u-clearfix">
<p><strong>百度网盘扫码: </strong><div class="wpkqcg_qrcode_wrapper">
 <input type="hidden" id="wpkqcg_qrcode_outputimg_06af90f6e1582825_size" value="200" />
 <input type="hidden" id="wpkqcg_qrcode_outputimg_06af90f6e1582825_content" value="https://pan.baidu.com/s/1ygZPO9qLh1DzRchPx_pYFw?pwd=9962" />
 <img src="" class="wpkqcg_qrcode" alt="QR Code"></div></p>
<p><strong>提取码: 9962</strong></p>
<p><strong>迅雷链接：<a href="https://pan.xunlei.com/s/VOtCtz69Vdn2XGzLDEJwIDtYA1?pwd=kzmu">https://pan.xunlei.com/s/VOtCtz69Vdn2XGzLDEJwIDtYA1?pwd=kzmu</a></strong></p>
<p><strong>GOFILE</strong><strong>盘下载</strong><strong>=<a href="https://gofile.io/d/AWLgNp">https://gofile.io/d/AWLgNp</a></strong></p>
<p><strong>夸克网盘扫码：<div class="wpkqcg_qrcode_wrapper">
 <input type="hidden" id="wpkqcg_qrcode_outputimg_396af90f6e1600935_content" value="https://pan.quark.cn/s/7b27a5141a3d" />
 <img src="" class="wpkqcg_qrcode" alt="QR Code"></div></strong></p>
<p><strong>解压密码:laoquzhang.com</strong></p>
</div></article>
"""

# 二维码页里塞了侧边栏推广，不能被当成游戏链接
QR_WITH_ADS = """
<article class="article-content"><div class="entry-content">
<p><strong>百度网盘扫码: </strong><div class="wpkqcg_qrcode_wrapper">
 <input type="hidden" id="wpkqcg_qrcode_outputimg_aaaa_content" value="https://pan.baidu.com/s/1realRealReal?pwd=abcd" /></div></p>
</div></article>
<aside class="sidebar"><a href="https://bobopai.com/promo">推广</a>
<a href="https://pan.baidu.com/s/1Vrpjt1Gmb1Tgg8T4XBHzxQ?pwd=dysb">侧栏广告盘</a></aside>
"""

# ---------------------------------------------------------------- 用例

items = g.parse_list(LIST_HTML)
check("列表页解析出 1 条", len(items) == 1, str(len(items)))
if items:
    it = items[0]
    check("文章 id", it["post_id"] == "125980", it["post_id"])
    check("文章链接", it["post_url"].endswith("/125980.html"), it["post_url"])
    check("标题完整", it["title"].startswith("集合啦! 动物森友"), it["title"][:20])
    check("分类", it["cats"] == "PC PLAY", it["cats"])
    check("日期", it["date"] == "2026-11-15", it["date"])
    name, note = g.split_title("重生2 我独自逆袭|豪华中文|Build.26623866|解压即撸|")
    check("标题拆分", name == "重生2 我独自逆袭" and "豪华中文" in note, f"{name} / {note}")

card = g.parse_qr_page(QR_CARD_HTML)
check("卡片式：百度", card["links"].get("baidu") ==
      ["https://pan.baidu.com/s/1RiEdoriDSzb1idnNlYR2GQ?pwd=wpn4"], str(card["links"].get("baidu")))
check("卡片式：夸克", card["links"].get("quark") ==
      ["https://pan.quark.cn/s/dff2a5a094c6"], str(card["links"].get("quark")))
check("卡片式：迅雷", card["links"].get("xunlei") ==
      ["https://pan.xunlei.com/s/VP6OIQey518tg-II5HwUcgS8A1?pwd=pajf"], str(card["links"].get("xunlei")))
check("卡片式：提取码", card["codes"].get("baidu") == "wpn4", str(card["codes"]))
check("卡片式：解压密码", card["unzip"] == "laoquzhang.com", card["unzip"])

plug = g.parse_qr_page(QR_PLUGIN_HTML)
check("插件式：百度", plug["links"].get("baidu") ==
      ["https://pan.baidu.com/s/1ygZPO9qLh1DzRchPx_pYFw?pwd=9962"], str(plug["links"].get("baidu")))
check("插件式：夸克", plug["links"].get("quark") ==
      ["https://pan.quark.cn/s/7b27a5141a3d"], str(plug["links"].get("quark")))
check("插件式：迅雷", plug["links"].get("xunlei") ==
      ["https://pan.xunlei.com/s/VOtCtz69Vdn2XGzLDEJwIDtYA1?pwd=kzmu"], str(plug["links"].get("xunlei")))
check("插件式：GoFile 归到其他盘", plug["links"].get("gofile") ==
      ["https://gofile.io/d/AWLgNp"], str(plug["links"].get("gofile")))
check("插件式：提取码", plug["codes"].get("baidu") == "9962", str(plug["codes"]))
check("插件式：没有把图片地址当链接", all("wpkqcg" not in u for v in plug["links"].values() for u in v))

ads = g.parse_qr_page(QR_WITH_ADS)
check("正文外的侧栏推广被排除",
      ads["links"].get("baidu") == ["https://pan.baidu.com/s/1realRealReal?pwd=abcd"],
      str(ads["links"].get("baidu")))

check("go 页跳转解析",
      g.parse_go("<script type='text/javascript'>window.location='https://520.gamers520.com/39530.html'"
                 ";setTimeout(function(){window.close()},5000)</script>")
      == "https://520.gamers520.com/39530.html")
check("go 页无跳转时返回空", g.parse_go("<p>请登录</p>") == "")
check("域名识别：夸克", g.classify("https://pan.quark.cn/s/abc")[0] == "quark")
check("域名识别：阿里", g.classify("https://www.alipan.com/s/abc")[0] == "aliyun")
check("域名识别：未知", g.classify("https://bobopai.com/x")[0] is None)

# ---------------------------------------------------------------- Excel 库（唯一数据文件）
import tempfile

tmp = Path(tempfile.gettempdir()) / "g520_selftest.xlsx"
if tmp.exists():
    tmp.unlink()

rec = {
    "post_id": "125980", "post_url": "https://www.gamer520.com/125980.html",
    "title": "集合啦! 动物森友会|豪华中文|V3.0.3|",
    "name": "集合啦! 动物森友会", "note": "豪华中文 | V3.0.3",
    "cats": "PC PLAY", "date": "2026-11-15",
    "qr_url": "https://520.gamers520.com/42423.html",
    "unzip": "laoquzhang.com",
    "links": {"baidu": ["https://pan.baidu.com/s/1aaa?pwd=1111"],
              "quark": ["https://pan.quark.cn/s/bbb"],
              "xunlei": ["https://pan.xunlei.com/s/ccc?pwd=2222"]},
    "codes": {"baidu": "1111"}, "unknown": [],
    "status": "OK", "error": "",
    "fetched_at": "2026-11-15 10:30:00",
}
g.write_library([g.record_to_row(rec)], tmp, {"added": 1})
back = g.read_library(tmp)
check("库文件：写进去能读回来", len(back) == 1, str(len(back)))
check("库文件：名称/链接列对位", back and back[0][1] == "集合啦! 动物森友会"
      and back[0][5] == "https://pan.baidu.com/s/1aaa?pwd=1111", str(back[0][:6]) if back else "")
check("库文件：序号自动编号", back and back[0][0] == "1", back[0][0] if back else "")

known, retryable = g.scan_library(back)
check("库文件：已有游戏会被识别出来（用于跳过）",
      "https://www.gamer520.com/125980.html" in known)
check("库文件：成功行不重试", not retryable)

bad_row = list(back[0])
bad_row[g.COL_POST] = "https://www.gamer520.com/999999.html"
bad_row[g.COL_STATUS] = "失败：ConnectionError"
known2, retry2 = g.scan_library([bad_row])
check("库文件：失败行下次重试", "https://www.gamer520.com/999999.html" in retry2
      and "https://www.gamer520.com/999999.html" not in known2)

# 合并：已有 1 条 + 新增 1 条，去重后 2 条，且新日期排前面
rec2 = dict(rec, post_url="https://www.gamer520.com/126000.html",
            name="新游戏", date="2026-12-01", post_id="126000")
merged = {r[g.COL_POST]: r for r in back}
merged[rec2["post_url"]] = g.record_to_row(rec2)
g.write_library(list(merged.values()), tmp, {"added": 1})
back2 = g.read_library(tmp)
check("库文件：追加去重后 2 条", len(back2) == 2, str(len(back2)))
check("库文件：按日期倒序 + 重新编号",
      back2 and back2[0][1] == "新游戏" and back2[1][0] == "2",
      str([r[1] for r in back2]))
tmp.unlink(missing_ok=True)

print()
print(f"{PASS} passed, {FAIL} failed")
sys.exit(1 if FAIL else 0)
