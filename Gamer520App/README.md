# 520 游戏库（gamer520 安卓客户端）

把 `https://www.gamer520.com/` 做成一个安卓 App：移动端浏览、二维码自动识别、长按识别并复制网盘链接、全站广告拦截。

> 本应用只是浏览工具，不存储、不转载任何资源；所有内容均来自 gamer520.com。

---

## 1. 站点分析结论

| 项目 | 结论 |
| --- | --- |
| 建站方式 | WordPress + Ripro 主题（`wp-content/themes/ripro`），深色主题 `ripro-dark` |
| 首页 | 文章列表（IGN 推荐榜 + 24/7 更新流），分页用 `?paged=` / `/page/n/`，搜索用 `?s=关键词` |
| 文章页 | `https://www.gamer520.com/{id}.html`，正文为游戏介绍 + 截图 |
| 下载入口 | 侧边栏按钮 `立即下载` → `https://www.gamer520.com/go?post_id={id}` |
| 下载跳转 | `/go` 返回一段 JS：`window.location='https://520.gamers520.com/{子站id}.html'`，并在 5 秒后调用 `window.close()` |
| 二维码页 | `520.gamers520.com/{id}.html`，页面里是 `.bdp-container` 卡片网格，每个网盘一张二维码 |
| 二维码生成 | `https://api.qrserver.com/v1/create-qr-code/?size=150x150&data=<URL 编码后的网盘链接>`，所以链接其实就写在 img 的 `src` 里 |
| 网盘类型 | 百度网盘（带 `?pwd=`）、夸克网盘、迅雷网盘 |
| 广告/推广 | `.widget-adss` 广告位、`brand-badge-card` 引流卡、bobopai / laoquzhang 推广链接、悬浮 `rollbar`、登录弹窗 `popup-signup`、`site-notice` 公告遮罩 |
| 反扒脚本 | 全站注入 `setInterval(loop, 1)` + `debugger;` 的脚本，检测到调试就 `alert('不要扒我了')` 并刷新 |
| 统计 | Google `gtag`（googletagmanager） |

由此确定 App 的三个核心能力：

1. **WebView 内直接浏览**，不破坏站点自身的下载跳转链路；
2. **二维码识别双通道**：优先从 `api.qrserver.com/...?data=` 直接取出链接（零下载、瞬时），其它二维码图片再下载后用 ZXing 本地解码；
3. **广告三层拦截**：请求层（`shouldInterceptRequest` 域名/路径黑名单）+ 页面层（注入 CSS/JS 隐藏推广块）+ 弹窗层（禁用 `window.open`、禁止新窗口）。

---

## 2. 功能

- 深色原生外壳 + WebView，自动保存上次浏览位置
- **自动识别二维码**：页面加载后扫描所有二维码图片，识别成功的图片加绿色描边
- **识别后自动复制链接**（默认开启，可在菜单关闭）
- **长按任意二维码图片**即可识别，弹出链接卡片：复制 / 打开 / 分享
- 底部提示条：显示识别到的链接数量，一键「复制全部」「查看」
- 链接对话框显示网盘类型与提取码（百度 `pwd=`）
- 菜单内可开关：自动识别、自动复制、广告拦截（显示已拦截数量）、重新扫描
- 全站广告拦截：域名黑名单 + URL 片段规则 + 元素隐藏，可一键开关
- 屏蔽站点的反扒脚本（`debugger` 陷阱、`alert('不要扒我了')`、`window.close()`）
- 屏蔽 `window.open` 弹窗 / 弹底广告
- 支持文件下载（系统 DownloadManager）、分享、用系统浏览器打开
- 搜索、回首页、双击返回退出
- 支持从其它应用用 `gamer520.com` 链接直接打开本 App

---

## 3. 目录结构

```
Gamer520App/
├─ app/src/main/java/com/gamer520/app/
│  ├─ MainActivity.java   界面、WebView、菜单、链接弹窗、下载
│  ├─ QrBridge.java       JS -> Java 桥（scan / longPress / log）
│  ├─ QrDecoder.java      二维码解码（QR 服务直取 + ZXing）
│  ├─ AdBlocker.java      请求层广告拦截
│  ├─ Net.java            带 Cookie 的图片下载
│  └─ Prefs.java          设置项
├─ app/src/main/assets/
│  ├─ inject.js           页面注入脚本（广告隐藏 + 二维码扫描 + 长按）
│  └─ blocklist.txt       广告域名 / URL 片段规则
├─ app/src/main/res/      布局、颜色、图标
└─ app/libs/core-3.5.3.jar  ZXing（离线内置，无需联网拉依赖）
```

---

## 4. 编译

### Android Studio（推荐）

1. 用 Android Studio 打开 `Gamer520App` 目录；
2. 等待 Gradle 同步（首次会下载 AGP，需联网）；
3. `Build > Build Bundle(s) / APK(s) > Build APK(s)`。

### 命令行

```bat
:: 需要 JDK 17 + Android SDK（platform 34、build-tools 34.0.0）
set JAVA_HOME=C:\path\to\jdk-17
set ANDROID_HOME=C:\path\to\android-sdk
gradle -p Gamer520App assembleRelease
```

产物：`app/build/outputs/apk/release/app-release.apk`

已构建好的安装包：

| 项目 | 值 |
| --- | --- |
| APK | `D:\520\520游戏库-v1.0.0.apk` |
| 大小 | 279 KB |
| 最低系统 | Android 7.0（API 24） |
| 签名 | v2 已签名，`app/gamer520.jks`，口令 `gamer520520` |
| SHA-256 | `A7D6352783C903640183C06FEB4196B3DCA152CE8A0383E58FE75A0BF924DDCE` |

后续升级请保留同一签名，否则需要卸载重装。

---

## 5. 已验证

- **二维码解码**：用页面真实二维码图片跑 ZXing，成功解出
  `https://pan.baidu.com/s/1RiEdoriDSzb1idnNlYR2GQ?pwd=wpn4`、
  `https://pan.quark.cn/s/dff2a5a094c6`、
  `https://pan.xunlei.com/s/VP6OIQey518tg-II5HwUcgS8A1?pwd=pajf`（含提取码）。
- **页面脚本**：把真实首页与下载页 HTML 放进 jsdom，注入 `inject.js` 后 19 项断言全部通过
  （3 个二维码上报、提取码完整、推广卡/登录弹窗/悬浮条被隐藏、反扒 alert 被吞、`window.open` 被拦、长按上报、关闭广告拦截后样式移除等）。
- **编译**：`gradle clean assembleRelease` 通过；Android Lint 无 Error，仅有性能/兼容性提示。
- **签名**：`apksigner verify` 通过（APK Signature Scheme v2）。

---

## 6. 自定义

### 增加广告规则

编辑 `app/src/main/assets/blocklist.txt`：

```
example-ad.com     # 拦截该域名及所有子域
*advert*           # 拦截 URL 中包含 advert 的请求
@@gamer520.com     # 永远放行
```

改完重新打包即可，无需改代码。

### 调整隐藏的页面元素

编辑 `app/src/main/assets/inject.js` 里的 `AD_SELECTOR` 数组，选择器写法与 CSS 相同。

### 识别其它二维码

`QrDecoder.fromProviderUrl()` 里列出了常见的「链接写在图片地址里」的二维码服务
（qrserver、Google Chart、QuickChart、goqr.me）。其它图片一律走本地 ZXing 解码，
所以页面里的静态二维码图片也能识别。

---

## 6. 已知限制

- 站点改版后，`.bdp-*` / 广告元素选择器可能需要跟着调整；
- 网盘页面（百度 / 夸克 / 迅雷）可能要求登录或安装它们自己的 App，这部分不在本工具范围内；
- 二维码识别依赖图片可访问，若图片域名被墙或加了防盗链，则只能点页面上的链接按钮；
- 请在遵守当地法律与站点条款的前提下使用。
