# 520 游戏库 · 工具集

把 [gamer520.com](https://www.gamer520.com/)（Switch520 / 520 游戏库）装进本地使用的一套工具：**一个安卓客户端**可以浏览站点、自动识别网盘二维码；**一个 Python 爬虫**把全站游戏的网盘直链导出成 Excel；外加两组离线测试与一份站点链路备忘。

> 本项目只做浏览与整理，不存储、不转载任何资源；所有内容版权归 gamer520.com 及其原作者。仅供个人学习与本地备份使用，请勿二次传播或商用。

---

## 1. 子项目一览

| 目录 | 是什么 | 技术栈 | 入口 |
| --- | --- | --- | --- |
| `Gamer520App/` | 安卓客户端：WebView 浏览站点、二维码自动识别/复制网盘链接、三层广告拦截 | Java 8 + Gradle 8.7 / AGP，ZXing 3.5.3 离线内置 | `build.bat` → `app-release.apk` |
| `crawler/` | 网盘链接爬虫：分类列表 → 文章页 → `/go` → 二维码页，增量去重后写入 Excel | Python 3.8+ / requests + openpyxl | `运行爬虫.bat` 或 `gamer520_spider.py` |
| `jsdomtest/` | 安卓注入脚本 `inject.js` 的离线功能测试（19 项断言，跑真实页面 HTML） | Node.js + jsdom 29 | `node test.js` |
| `qtest/` | ZXing 二维码解码验证（用页面真实二维码图片跑一遍） | Java + ZXing（JDK 自带 AWT） | `javac QrTest.java` |
| `tools/` | 本地工具链（JDK 17.0.21、Gradle 8.7、Android cmdline-tools），**不入库** | — | — |

各子项目的详细说明见 `Gamer520App/README.md`、`crawler/README.md`。

---

## 2. 目录结构

```
520/
├─ Gamer520App/                    安卓客户端（Gradle 工程）
│  ├─ app/src/main/java/com/gamer520/app/
│  │  ├─ MainActivity.java         界面、WebView、菜单、链接弹窗、下载
│  │  ├─ QrBridge.java             JS → Java 桥（scan / longPress / log）
│  │  ├─ QrDecoder.java            二维码解码（QR 服务直取 + ZXing 兜底）
│  │  ├─ AdBlocker.java            请求层广告拦截
│  │  ├─ Net.java                  带 Cookie 的图片下载
│  │  └─ Prefs.java                设置项
│  ├─ app/src/main/assets/
│  │  ├─ inject.js                 页面注入：广告隐藏 + 二维码扫描 + 长按上报
│  │  └─ blocklist.txt             广告域名 / URL 片段规则
│  ├─ app/libs/core-3.5.3.jar      ZXing（离线内置，无需联网拉依赖）
│  └─ build.bat                    一键 assembleRelease
├─ crawler/                        网盘链接爬虫
│  ├─ gamer520_spider.py           主程序（HTTP + 正则，不下载图片）
│  ├─ selftest.py                  离线自检（32 项断言）
│  ├─ 运行爬虫.bat / 安装依赖.bat
│  └─ output/520游戏库.xlsx        唯一的数据文件（已含实测抓到的 40 条）
├─ jsdomtest/                      inject.js 的 jsdom 功能测试
├─ qtest/                          ZXing 解码验证
├─ 520游戏库-v1.0.0.apk            已签名的安装包（v1.0.0）
└─ Gamer520-v1.0.0.apk             同上，改名备份
```

---

## 3. 站点链路（两个工具共同的认知基础）

```
分类列表  /pcplay/page/2
   └─ 文章页  /125980.html                 ← 游戏名、发布日期、介绍
        └─ /go?post_id=125980              ← 返回一行 JS：window.location='…'
             └─ 520.gamers520.com/42423.html   ← 百度/夸克/迅雷二维码 + 提取码 + 解压密码
```

站点是 WordPress + Ripro 深色主题（`ripro-dark`）。二维码页上的二维码由
`https://api.qrserver.com/v1/create-qr-code/?size=150x150&data=<URL 编码后的网盘链接>`
生成 —— **链接其实就写在 `img` 的 `src` 里**，所以安卓端可以零下载直接取出，爬虫端只需正则。

原文里链接有三种藏法，两个工具都覆盖了：

| 格式 | 链接在哪 | 出现场景 |
| --- | --- | --- |
| A 卡片式 | `<img src="api.qrserver.com/…&data=…">` | 现在的新文章 |
| B 插件式（Kaya QR） | `<input id="wpkqcg_…_content" value="…">` | 较早的文章 |
| C 正文直链 | `<a href="https://pan.xunlei.com/…">` | 各时期都有，常与 A/B 并存 |

站点还有反扒脚本（全站 `setInterval(loop, 1)` + `debugger;`，命中后 `alert('不要扒我了')` 并刷新），以及 WAF 限流（实测 `--workers 4 --delay 0.5` 跑完 40 个游戏后整域名被掐断十几分钟）。

---

## 4. 快速开始

### 4.1 安卓客户端

```bat
:: 需要 JDK 17 + Android SDK（platform 34 / build-tools 34.0.0）
cd Gamer520App
build.bat
:: 产物：app\build\outputs\apk\release\app-release.apk
```

或用 Android Studio 直接打开 `Gamer520App/` 目录，Gradle 同步后 Build APK。

已签名的现成安装包：根目录 `520游戏库-v1.0.0.apk`（279 KB，最低 Android 7.0 / API 24，v2 签名，SHA-256 `A7D6352783C903640183C06FEB4196B3DCA152CE8A0383E58FE75A0BF924DDCE`）。后续升级请沿用同一签名，否则需卸载重装。

`build.bat` 里默认把 `JAVA_HOME` / `ANDROID_HOME` / Gradle 指向 `D:\520\...`，**换机器或换目录时先改这三处**（或提前设好同名环境变量）。

### 4.2 爬虫

```bat
cd crawler
安装依赖.bat                        :: pip install requests openpyxl
python gamer520_spider.py --cat pcplay -p 2       :: PC游戏前 2 页，文件里有的自动跳过
python gamer520_spider.py --list-cats             :: 只看分类
python selftest.py                                :: 不联网自检，32 项断言
```

增量逻辑：以 Excel 的「详情页」列为去重依据，已抓过的不再发请求；状态为「失败」的会自动重试；`--refresh` 强制原地更新。

常用参数：`--cat` 分类、`-p/--pages` 页数、`-s/--start` 起始页、`--workers` 线程（别超 4）、`--delay` 请求间隔（默认 2.0s）、`--limit` 调试用、`--out` 换文件。

### 4.3 离线测试

```bat
cd jsdomtest
npm install          :: 只有 jsdom 一个依赖
node test.js         :: 19 项断言，全 PASS 说明 inject.js 没坏

cd ..\qtest
javac -cp ..\Gamer520App\app\libs\core-3.5.3.jar QrTest.java
java  -cp .;..\Gamer520App\app\libs\core-3.5.3.jar QrTest qr1.png qr2.png
```

`jsdomtest/test.js` 里读取的是 `D:/520/...` 绝对路径，**换目录后需改第 6~8 行**。

---

## 5. 关于仓库体积

工作目录原始体积约 **1.8 GB**，其中绝大部分是工具链和构建缓存，已由 `.gitignore` 排除，实际入库仅几十个源文件：

| 被排除 | 体积 | 原因 |
| --- | --- | --- |
| `tools/`（jdk.zip / gradle.zip / cmdline-tools.zip / JDK 解压目录） | 904 M | 含 >100 MB 单文件，GitHub 会直接拒收；按需自备即可 |
| `.gradle-home/` | 423 M | Gradle 依赖缓存 |
| `android-sdk/` | 419 M | Android SDK |
| `jsdomtest/node_modules/` | 26 M | `npm install` 可重建 |
| `**/build/`、`*.zip`、`*.apk`、`*.log` | — | 构建产物与日志 |

### 签名文件不入库（重要）

`Gamer520App/app/gamer520.jks`（签名密钥库）与 `Gamer520App/keystore.properties`（含 `storePassword` / `keyPassword` 明文）**有意被忽略**。若把它们公开，任何人都能用同一签名给你伪造更新包。构建 release 时请自行放置这两个文件，或在 `build.gradle` 里改用环境变量读取。

---

## 6. 已知限制

- 站点改版后，`inject.js` 里的 `AD_SELECTOR`、`blocklist.txt` 规则、爬虫的解析正则可能都需要跟着调；
- 「图片型二维码」（`<img src="…/uploads/xxx.png">`，`src` 里没有 `data=`、也不是插件 input）爬虫解析不到，安卓端可走 ZXing 本地解码；
- 网盘页面（百度 / 夸克 / 迅雷）可能要求登录或装它们自己的 App，不在本工具范围内；
- 爬虫受站点 WAF 限流约束，建议按天增量（`-p 2`），不要长时间高频跑；
- 请在遵守当地法律与站点条款的前提下使用。

---

## 7. 免责声明

本项目为个人学习用途的技术实践（WebView 套壳、二维码识别、广告拦截、HTTP 抓取与 Excel 落盘），不含任何游戏资源本体，也不提供下载服务。所有游戏介绍、图片、网盘链接均指向 gamer520.com 及其跳转的第三方网盘，版权归各自权利人所有。使用者应自行承担合规责任。
