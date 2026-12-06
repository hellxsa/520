package com.gamer520.app;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.DownloadManager;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.Log;
import android.view.Gravity;
import android.view.Menu;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.webkit.CookieManager;
import android.webkit.DownloadListener;
import android.webkit.JsResult;
import android.webkit.URLUtil;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public class MainActivity extends Activity implements QrBridge.Listener {

    private static final String TAG = "G520";
    private static final String HOME = "https://www.gamer520.com/";
    private static final int REQ_STORAGE = 11;
    private static final int PAGE_BG = 0xFF0B0C10;

    private WebView webView;
    private ProgressBar progress;
    private View loadingBox;
    private TextView tvTitle;
    private TextView tvHint;
    private View bottomBar;
    private ImageButton btnBack;
    private ImageButton btnRefresh;
    private ImageButton btnScan;
    private ImageButton btnMenu;

    private Prefs prefs;
    private final Handler ui = new Handler(Looper.getMainLooper());

    private String injectJs = "";
    private String pageUrl = HOME;
    private long lastBackPress;
    private long lastLongPressAt;
    private String lastLongPressSrc = "";

    private final List<QrLink> links = new ArrayList<>();
    private final Set<String> scanned = new HashSet<>();
    private final Set<String> linkKeys = new HashSet<>();
    private int generation = 0;

    private String pendingUrl;
    private String pendingUa;
    private String pendingCd;
    private String pendingMime;

    static final class QrLink {
        final String src;
        final String alt;
        final String url;

        QrLink(String src, String alt, String url) {
            this.src = src;
            this.alt = alt;
            this.url = url;
        }
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_main);

        prefs = new Prefs(this);
        AdBlocker.get().init(this);
        injectJs = readAsset("inject.js");

        webView = findViewById(R.id.webview);
        progress = findViewById(R.id.progress);
        loadingBox = findViewById(R.id.loadingBox);
        tvTitle = findViewById(R.id.tvTitle);
        tvHint = findViewById(R.id.tvHint);
        bottomBar = findViewById(R.id.bottomBar);
        btnBack = findViewById(R.id.btnBack);
        btnRefresh = findViewById(R.id.btnRefresh);
        btnScan = findViewById(R.id.btnScan);
        btnMenu = findViewById(R.id.btnMenu);

        configureWebView();

        btnBack.setOnClickListener(v -> onBackPressed());
        btnRefresh.setOnClickListener(v -> webView.reload());
        btnScan.setOnClickListener(v -> scanNow());
        btnMenu.setOnClickListener(v -> showMenu());
        findViewById(R.id.btnCopyAll).setOnClickListener(v -> copyAll(links));
        findViewById(R.id.btnViewLinks).setOnClickListener(
                v -> showLinksDialog("本页二维码链接", new ArrayList<>(links)));
        findViewById(R.id.btnHideBar).setOnClickListener(v -> bottomBar.setVisibility(View.GONE));

        if (state != null) {
            webView.restoreState(state);
        }
        if (webView.getUrl() == null || "about:blank".equals(webView.getUrl())) {
            webView.loadUrl(startUrl());
        }
    }

    private String startUrl() {
        if (getIntent() != null && getIntent().getData() != null) {
            String url = getIntent().getData().toString();
            if (url.startsWith("http")) return url;
        }
        String last = prefs.lastUrl();
        return (last == null || last.isEmpty()) ? HOME : last;
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (intent.getData() != null) {
            String url = intent.getData().toString();
            if (url.startsWith("http")) webView.loadUrl(url);
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private void configureWebView() {
        WebSettings s = webView.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setUseWideViewPort(true);
        s.setLoadWithOverviewMode(true);
        s.setSupportZoom(true);
        s.setBuiltInZoomControls(true);
        s.setDisplayZoomControls(false);
        s.setJavaScriptCanOpenWindowsAutomatically(false);
        s.setSupportMultipleWindows(false);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_ALWAYS_ALLOW);
        s.setCacheMode(WebSettings.LOAD_DEFAULT);
        s.setDefaultTextEncodingName("utf-8");
        s.setTextZoom(prefs.textZoom());
        s.setMediaPlaybackRequiresUserGesture(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setSaveFormData(false);

        String ua = s.getUserAgentString();
        if (ua != null && !ua.contains("Gamer520App")) {
            s.setUserAgentString(ua + " Gamer520App/1.0");
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            s.setSafeBrowsingEnabled(false);
        }

        webView.setBackgroundColor(PAGE_BG);
        webView.setHorizontalScrollBarEnabled(false);
        webView.setVerticalScrollBarEnabled(false);
        webView.setOverScrollMode(View.OVER_SCROLL_NEVER);

        CookieManager cookies = CookieManager.getInstance();
        cookies.setAcceptCookie(true);
        cookies.setAcceptThirdPartyCookies(webView, true);

        webView.addJavascriptInterface(new QrBridge(this), "G520App");
        webView.setWebViewClient(new Client());
        webView.setWebChromeClient(new Chrome());
        webView.setDownloadListener(new DownloadListener() {
            @Override
            public void onDownloadStart(String url, String userAgent, String disposition,
                                        String mime, long length) {
                handleDownload(url, userAgent, disposition, mime);
            }
        });
        webView.setOnLongClickListener(v -> onWebViewLongClick());

        if (BuildConfig.DEBUG) {
            WebView.setWebContentsDebuggingEnabled(true);
        }
    }

    // ------------------------------------------------------------------ web client

    private class Client extends WebViewClient {

        @Override
        public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
            return handleUri(request.getUrl(), request.isForMainFrame());
        }

        @SuppressWarnings("deprecation")
        @Override
        public boolean shouldOverrideUrlLoading(WebView view, String url) {
            return handleUri(Uri.parse(url), true);
        }

        @Override
        public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
            return intercept(request.getUrl().toString());
        }

        @SuppressWarnings("deprecation")
        @Override
        public WebResourceResponse shouldInterceptRequest(WebView view, String url) {
            return intercept(url);
        }

        @Override
        public void onPageStarted(WebView view, String url, Bitmap favicon) {
            pageUrl = url;
            if (url != null && url.startsWith("http")) prefs.setLastUrl(url);
            startNewPage();
            injectScript();
            progress.setVisibility(View.VISIBLE);
            progress.setProgress(3);
        }

        @Override
        public void onPageFinished(WebView view, String url) {
            injectScript();
            hideLoading();
            progress.setVisibility(View.INVISIBLE);
            ui.postDelayed(MainActivity.this::scanNow, 700);
            ui.postDelayed(MainActivity.this::scanNow, 2600);
            ui.postDelayed(MainActivity.this::scanNow, 5200);
        }

        @Override
        public void onPageCommitVisible(WebView view, String url) {
            hideLoading();
        }

        @Override
        public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
            if (request == null || !request.isForMainFrame()) return;
            int code = Build.VERSION.SDK_INT >= Build.VERSION_CODES.M ? error.getErrorCode() : -1;
            if (code == WebViewClient.ERROR_UNSUPPORTED_SCHEME) return;
            showError(request.getUrl().toString());
        }

        @SuppressWarnings("deprecation")
        @Override
        public void onReceivedError(WebView view, int errorCode, String description, String failingUrl) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) return;
            showError(failingUrl);
        }
    }

    private WebResourceResponse intercept(String url) {
        if (!prefs.adblock() || url == null) return null;
        if (AdBlocker.get().isBlocked(url)) {
            AdBlocker.get().countBlocked();
            return AdBlocker.emptyResponse();
        }
        return null;
    }

    private class Chrome extends WebChromeClient {
        @Override
        public void onProgressChanged(WebView view, int newProgress) {
            progress.setProgress(newProgress);
            if (newProgress >= 100) {
                progress.setVisibility(View.INVISIBLE);
            } else {
                progress.setVisibility(View.VISIBLE);
            }
        }

        @Override
        public void onReceivedTitle(WebView view, String title) {
            if (!TextUtils.isEmpty(title)) {
                tvTitle.setText(title.length() > 40 ? title.substring(0, 40) + "…" : title);
            }
        }

        @Override
        public boolean onCreateWindow(WebView view, boolean isDialog, boolean isUserGesture,
                                      android.os.Message resultMsg) {
            return false; // never open popup windows / pop-unders
        }

        @Override
        public boolean onJsAlert(WebView view, String url, String message, JsResult result) {
            if (message != null && (message.contains("扒") || message.contains("debug"))) {
                result.cancel();
                return true;
            }
            return super.onJsAlert(view, url, message, result);
        }
    }

    private boolean handleUri(Uri uri, boolean mainFrame) {
        if (uri == null) return true;
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);

        if (scheme.equals("http") || scheme.equals("https")) {
            String url = uri.toString();
            if (prefs.adblock() && AdBlocker.get().isBlocked(url)) {
                AdBlocker.get().countBlocked();
                return true;
            }
            // main frame stays in-app, sub frames (ads) are dropped
            return !mainFrame;
        }
        if (scheme.equals("javascript") || scheme.equals("about") || scheme.equals("data")
                || scheme.equals("blob")) {
            return false;
        }
        if (scheme.equals("intent")) {
            try {
                Intent intent = Intent.parseUri(uri.toString(), Intent.URI_INTENT_SCHEME);
                startActivity(intent);
            } catch (Exception e) {
                String fallback = null;
                try {
                    Intent intent = Intent.parseUri(uri.toString(), Intent.URI_INTENT_SCHEME);
                    fallback = intent.getStringExtra("browser_fallback_url");
                } catch (Exception ignored) {
                }
                if (fallback != null) {
                    webView.loadUrl(fallback);
                } else {
                    copyToClipboard(uri.toString(), "链接已复制");
                }
            }
            return true;
        }
        if (scheme.equals("magnet") || scheme.equals("thunder") || scheme.equals("ed2k")) {
            copyToClipboard(uri.toString(), "已复制下载链接");
            return true;
        }
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, uri));
        } catch (Exception e) {
            copyToClipboard(uri.toString(), "已复制链接");
        }
        return true;
    }

    // ------------------------------------------------------------------ page script

    private void injectScript() {
        if (webView == null || injectJs.isEmpty()) return;
        String cfg = "window.__G520Cfg={adblock:" + prefs.adblock()
                + ",autoScan:" + prefs.autoScan() + "};";
        webView.evaluateJavascript("(function(){" + cfg + injectJs + "\n})();", null);
    }

    private void startNewPage() {
        generation++;
        links.clear();
        scanned.clear();
        linkKeys.clear();
        bottomBar.setVisibility(View.GONE);
    }

    private void scanNow() {
        if (webView == null) return;
        webView.evaluateJavascript(
                "(function(){try{if(window.__G520&&window.__G520.rescan)window.__G520.rescan(true);}catch(e){}})();",
                null);
    }

    // ------------------------------------------------------------------ QR results

    @Override
    public void onScanRequest(String json) {
        final int gen = generation;
        ui.post(() -> parseScan(json, gen));
    }

    @Override
    public void onLongPress(String json) {
        ui.post(() -> handleLongPress(json));
    }

    private void parseScan(String json, int gen) {
        if (gen != generation) return;
        JSONArray array;
        try {
            array = new JSONArray(json);
        } catch (Exception e) {
            return;
        }
        for (int i = 0; i < array.length(); i++) {
            JSONObject item = array.optJSONObject(i);
            if (item == null) continue;
            final String src = item.optString("src", "");
            final String alt = item.optString("alt", "");
            if (src.isEmpty() || !scanned.add(src)) continue;

            String fast = QrDecoder.fromProviderUrl(src);
            if (fast != null) {
                addLink(gen, src, alt, fast);
                continue;
            }
            QrDecoder.decodeAsync(src, pageUrl, gen, (g, text) -> {
                if (text != null) addLink(g, src, alt, text);
            });
        }
    }

    private void addLink(final int gen, final String src, final String alt, final String text) {
        ui.post(() -> {
            if (isFinishing() || isDestroyed()) return;
            if (gen != generation) return;
            String url = text == null ? "" : text.trim();
            if (url.isEmpty() || url.length() > 4000) return;
            for (QrLink existing : links) {
                if (existing.src.equals(src)) return;
            }
            String key = url.toLowerCase(Locale.ROOT);
            if (!linkKeys.add(key)) return;

            QrLink link = new QrLink(src, alt, url);
            links.add(link);
            markInPage(src);
            updateBottomBar();

            if (prefs.autoCopy() && links.size() == 1) {
                copyToClipboard(url, "已自动复制：" + labelFor(url));
            }
        });
    }

    private void markInPage(String src) {
        if (webView == null) return;
        webView.evaluateJavascript(
                "window.__G520&&window.__G520.mark(" + jsString(src) + ",true);", null);
    }

    private void updateBottomBar() {
        if (links.isEmpty()) {
            bottomBar.setVisibility(View.GONE);
            return;
        }
        tvHint.setText("已识别 " + links.size() + " 个二维码链接");
        bottomBar.setVisibility(View.VISIBLE);
    }

    private void handleLongPress(String json) {
        final String src;
        final String alt;
        try {
            JSONObject obj = new JSONObject(json);
            src = obj.optString("src", "");
            alt = obj.optString("alt", "");
        } catch (Exception e) {
            return;
        }
        if (src.isEmpty()) return;

        long now = System.currentTimeMillis();
        if (src.equals(lastLongPressSrc) && now - lastLongPressAt < 1200) return;
        lastLongPressSrc = src;
        lastLongPressAt = now;

        QrLink found = null;
        for (QrLink link : links) {
            if (link.src.equals(src)) found = link;
        }
        if (found == null) {
            String cached = QrDecoder.cached(src);
            if (cached == null) cached = QrDecoder.fromProviderUrl(src);
            if (cached != null) {
                addLink(generation, src, alt, cached);
                found = new QrLink(src, alt, cached);
            }
        }
        if (found != null) {
            showLinksDialog("二维码内容", Collections.singletonList(found));
            return;
        }

        final AlertDialog busy = new AlertDialog.Builder(this,
                android.R.style.Theme_Material_Dialog_Alert)
                .setTitle("识别二维码")
                .setMessage("正在识别，请稍候…")
                .setCancelable(false)
                .create();
        busy.show();

        final int gen = generation;
        QrDecoder.decodeAsync(src, pageUrl, gen, (g, text) -> {
            try {
                busy.dismiss();
            } catch (Exception ignored) {
            }
            if (isFinishing() || isDestroyed()) return;
            if (text == null) {
                toast("未识别到二维码内容，试试点击二维码下方按钮");
                return;
            }
            addLink(g, src, alt, text);
            markInPage(src);
            showLinksDialog("二维码内容", Collections.singletonList(new QrLink(src, alt, text)));
        });
    }

    private boolean onWebViewLongClick() {
        WebView.HitTestResult hit = webView.getHitTestResult();
        if (hit == null) return false;
        int type = hit.getType();
        if (type == WebView.HitTestResult.IMAGE_TYPE) {
            String extra = hit.getExtra();
            if (!TextUtils.isEmpty(extra)) {
                try {
                    JSONObject obj = new JSONObject();
                    obj.put("src", extra);
                    obj.put("alt", "");
                    handleLongPress(obj.toString());
                } catch (Exception ignored) {
                }
                return true;
            }
        }
        return false;
    }

    // ------------------------------------------------------------------ dialogs

    private void showLinksDialog(String title, List<QrLink> items) {
        if (isFinishing() || isDestroyed()) return;
        if (items == null || items.isEmpty()) {
            toast("暂未识别到二维码链接");
            return;
        }

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(18), dp(12), dp(18), dp(2));

        TextView header = new TextView(this);
        header.setText(title + " · " + items.size() + " 项");
        header.setTextColor(0xFFE5C185);
        header.setTextSize(16);
        header.setTypeface(Typeface.DEFAULT_BOLD);
        root.addView(header);

        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        for (QrLink link : items) {
            body.addView(buildLinkRow(link));
        }
        ScrollView scroll = new ScrollView(this);
        scroll.addView(body);
        int height = Math.min(dp(118) * items.size(), dp(420));
        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(height, dp(80))));

        final AlertDialog dialog = new AlertDialog.Builder(this,
                android.R.style.Theme_Material_Dialog_Alert)
                .setView(root)
                .setPositiveButton("复制全部", null)
                .setNegativeButton("关闭", null)
                .create();
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(v -> copyAll(items)));
        dialog.show();
    }

    private View buildLinkRow(QrLink link) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(0, dp(10), 0, dp(10));

        String pwd = pwdOf(link.url);
        TextView name = new TextView(this);
        name.setText(labelFor(link.url) + (pwd == null ? "" : "   提取码 " + pwd));
        name.setTextColor(0xFFE5C185);
        name.setTextSize(14);
        name.setTypeface(Typeface.DEFAULT_BOLD);
        row.addView(name);

        TextView url = new TextView(this);
        url.setText(link.url);
        url.setTextColor(0xFFC9CED8);
        url.setTextSize(12);
        url.setTextIsSelectable(true);
        url.setPadding(0, dp(4), 0, 0);
        row.addView(url);

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setPadding(0, dp(2), 0, 0);

        TextView copy = chip("复制");
        copy.setOnClickListener(v -> copyToClipboard(link.url,
                "已复制" + labelFor(link.url)));
        actions.addView(copy);

        TextView open = chip("打开");
        open.setOnClickListener(v -> openLink(link.url));
        actions.addView(open);

        TextView share = chip("分享");
        share.setOnClickListener(v -> shareText(link.url));
        actions.addView(share);

        row.addView(actions);
        return row;
    }

    private TextView chip(String text) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextSize(13);
        view.setTextColor(0xFFE5C185);
        view.setGravity(Gravity.CENTER);
        view.setPadding(dp(16), dp(7), dp(16), dp(7));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0x1FE5C185);
        bg.setCornerRadius(dp(16));
        bg.setStroke(dp(1), 0x66E5C185);
        view.setBackground(bg);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = dp(8);
        lp.topMargin = dp(8);
        view.setLayoutParams(lp);
        return view;
    }

    private void showMenu() {
        PopupMenu popup = new PopupMenu(this, btnMenu);
        Menu menu = popup.getMenu();
        menu.add(0, 1, 0, flag(prefs.autoScan()) + "自动识别二维码");
        menu.add(0, 2, 1, flag(prefs.autoCopy()) + "识别后自动复制链接");
        menu.add(0, 3, 2, flag(prefs.adblock()) + "屏蔽广告（已拦 "
                + AdBlocker.get().blockedCount() + "）");
        menu.add(0, 4, 3, "重新扫描二维码");
        menu.add(0, 5, 4, "查看本页链接（" + links.size() + "）");
        menu.add(0, 6, 5, "搜索游戏");
        menu.add(0, 7, 6, "回到首页");
        menu.add(0, 8, 7, "用浏览器打开");
        menu.add(0, 9, 8, "分享本页");
        menu.add(0, 10, 9, "关于 520 游戏库");

        popup.setOnMenuItemClickListener(item -> {
            switch (item.getItemId()) {
                case 1:
                    prefs.setAutoScan(!prefs.autoScan());
                    webView.evaluateJavascript("window.__G520&&window.__G520.setConfig({autoScan:"
                            + prefs.autoScan() + "});", null);
                    toast(prefs.autoScan() ? "已开启自动识别" : "已关闭自动识别");
                    if (prefs.autoScan()) scanNow();
                    break;
                case 2:
                    prefs.setAutoCopy(!prefs.autoCopy());
                    toast(prefs.autoCopy() ? "识别后会自动复制链接" : "已关闭自动复制");
                    break;
                case 3:
                    boolean on = !prefs.adblock();
                    prefs.setAdblock(on);
                    webView.evaluateJavascript("window.__G520&&window.__G520.setAdblock("
                            + on + ");", null);
                    toast(on ? "广告拦截已开启" : "广告拦截已关闭");
                    break;
                case 4:
                    scanNow();
                    toast("正在扫描页面二维码…");
                    break;
                case 5:
                    showLinksDialog("本页二维码链接", new ArrayList<>(links));
                    break;
                case 6:
                    showSearch();
                    break;
                case 7:
                    webView.loadUrl(HOME);
                    break;
                case 8:
                    try {
                        startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(webView.getUrl())));
                    } catch (Exception e) {
                        toast("没有可用的浏览器");
                    }
                    break;
                case 9:
                    shareText(webView.getUrl());
                    break;
                case 10:
                    showAbout();
                    break;
                default:
                    break;
            }
            return true;
        });
        popup.show();
    }

    private void showSearch() {
        final EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setHint("输入游戏名称 / 关键词");
        input.setTextColor(0xFFECEFF4);
        input.setHintTextColor(0xFF8A909C);

        FrameLayout wrap = new FrameLayout(this);
        wrap.setPadding(dp(20), dp(4), dp(20), 0);
        wrap.addView(input, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        AlertDialog dialog = new AlertDialog.Builder(this,
                android.R.style.Theme_Material_Dialog_Alert)
                .setTitle("搜索游戏")
                .setView(wrap)
                .setPositiveButton("搜索", (d, w) -> {
                    String q = input.getText().toString().trim();
                    if (!q.isEmpty()) webView.loadUrl(HOME + "?s=" + Uri.encode(q));
                })
                .setNegativeButton("取消", null)
                .create();
        dialog.show();
        input.requestFocus();
        if (dialog.getWindow() != null) {
            dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
        }
    }

    private void showAbout() {
        String text = "520 游戏库  v1.0.0\n\n"
                + "· 内置 gamer520.com 移动端浏览体验\n"
                + "· 自动识别页面二维码，提取百度 / 夸克 / 迅雷网盘链接\n"
                + "· 长按任意二维码图片即可识别并复制链接\n"
                + "· 网络层 + 页面层双重广告拦截\n"
                + "· 支持下载、分享、调用浏览器\n\n"
                + "已拦截广告请求：" + AdBlocker.get().blockedCount() + " 个\n\n"
                + "本应用仅是浏览工具，所有内容来自 gamer520.com。";
        new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle("关于")
                .setMessage(text)
                .setPositiveButton("我知道了", null)
                .show();
    }

    // ------------------------------------------------------------------ actions

    private void copyAll(List<QrLink> items) {
        if (items == null || items.isEmpty()) {
            toast("还没有识别到链接");
            return;
        }
        StringBuilder sb = new StringBuilder();
        for (QrLink link : items) {
            if (sb.length() > 0) sb.append('\n');
            sb.append(labelFor(link.url)).append("：").append(link.url);
        }
        copyToClipboard(sb.toString(), "已复制 " + items.size() + " 个链接");
    }

    private void openLink(String url) {
        if (url == null) return;
        String value = url.trim();
        if (value.startsWith("http://") || value.startsWith("https://")) {
            webView.loadUrl(value);
            return;
        }
        if (value.startsWith("magnet:") || value.startsWith("thunder://")
                || value.startsWith("ed2k://")) {
            copyToClipboard(value, "已复制下载链接");
            return;
        }
        copyToClipboard(value, "已复制内容");
    }

    private void shareText(String text) {
        if (TextUtils.isEmpty(text)) return;
        Intent intent = new Intent(Intent.ACTION_SEND);
        intent.setType("text/plain");
        intent.putExtra(Intent.EXTRA_TEXT, text);
        try {
            startActivity(Intent.createChooser(intent, "分享"));
        } catch (Exception e) {
            toast("分享失败");
        }
    }

    private void copyToClipboard(String text, String message) {
        if (text == null) return;
        try {
            ClipboardManager manager = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            if (manager != null) {
                manager.setPrimaryClip(ClipData.newPlainText("520游戏库", text));
            }
            toast(message);
        } catch (Exception e) {
            toast("复制失败");
        }
    }

    private void handleDownload(String url, String userAgent, String disposition, String mime) {
        if (url == null) return;
        if (!url.startsWith("http")) {
            copyToClipboard(url, "链接已复制");
            return;
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q
                && checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE)
                != PackageManager.PERMISSION_GRANTED) {
            pendingUrl = url;
            pendingUa = userAgent;
            pendingCd = disposition;
            pendingMime = mime;
            requestPermissions(new String[]{android.Manifest.permission.WRITE_EXTERNAL_STORAGE},
                    REQ_STORAGE);
            return;
        }
        startDownload(url, userAgent, disposition, mime);
    }

    private void startDownload(String url, String userAgent, String disposition, String mime) {
        try {
            String name = URLUtil.guessFileName(url, disposition, mime);
            DownloadManager.Request request = new DownloadManager.Request(Uri.parse(url));
            request.setMimeType(mime);
            request.setTitle(name);
            request.setDescription("520游戏库下载");
            request.setNotificationVisibility(
                    DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
            request.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name);
            if (!TextUtils.isEmpty(userAgent)) {
                request.addRequestHeader("User-Agent", userAgent);
            }
            String cookie = CookieManager.getInstance().getCookie(url);
            if (cookie != null) request.addRequestHeader("Cookie", cookie);
            DownloadManager manager = (DownloadManager) getSystemService(DOWNLOAD_SERVICE);
            if (manager != null) {
                manager.enqueue(request);
                toast("已开始下载：" + name);
            }
        } catch (Exception e) {
            toast("下载失败：" + e.getMessage());
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        if (requestCode == REQ_STORAGE) {
            if (results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED
                    && pendingUrl != null) {
                startDownload(pendingUrl, pendingUa, pendingCd, pendingMime);
            } else {
                toast("没有存储权限，无法下载");
            }
            pendingUrl = null;
        }
    }

    // ------------------------------------------------------------------ system

    private void hideLoading() {
        if (loadingBox.getVisibility() != View.GONE) {
            loadingBox.setVisibility(View.GONE);
        }
    }

    private void showError(String url) {
        hideLoading();
        String safeUrl = url == null ? HOME : url;
        String html = "<!DOCTYPE html><html><head><meta charset=\"utf-8\">"
                + "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">"
                + "<style>body{background:#0b0c10;color:#eceff4;font-family:-apple-system,"
                + "sans-serif;text-align:center;padding:64px 28px;line-height:1.7}"
                + "h2{font-size:18px;margin-bottom:8px}p{color:#9aa0ae;font-size:13px}"
                + "a{display:inline-block;margin-top:22px;color:#e5c185;border:1px solid #e5c185;"
                + "padding:10px 26px;border-radius:22px;text-decoration:none}</style></head><body>"
                + "<h2>页面加载失败</h2><p>请检查网络后重试，或稍后再试。</p>"
                + "<a href=\"" + safeUrl.replace("\"", "&quot;") + "\">重新加载</a>"
                + "</body></html>";
        webView.loadDataWithBaseURL(safeUrl, html, "text/html", "utf-8", null);
    }

    @Override
    public void onBackPressed() {
        if (webView != null && webView.canGoBack()) {
            webView.goBack();
            return;
        }
        long now = System.currentTimeMillis();
        if (now - lastBackPress < 2000) {
            super.onBackPressed();
            return;
        }
        lastBackPress = now;
        toast("再按一次退出");
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        if (webView != null) webView.saveState(outState);
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (webView != null) webView.onPause();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (webView != null) webView.onResume();
    }

    @Override
    protected void onDestroy() {
        try {
            if (webView != null) {
                webView.stopLoading();
                webView.setWebChromeClient(null);
                webView.setWebViewClient(null);
                webView.destroy();
                webView = null;
            }
        } catch (Exception ignored) {
        }
        super.onDestroy();
    }

    // ------------------------------------------------------------------ helpers

    private String readAsset(String name) {
        try (InputStream in = getAssets().open(name)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) != -1) out.write(buffer, 0, read);
            return out.toString("UTF-8");
        } catch (Exception e) {
            Log.e(TAG, "cannot read asset " + name, e);
            return "";
        }
    }

    private int dp(int value) {
        return Math.round(getResources().getDisplayMetrics().density * value);
    }

    private void toast(String message) {
        if (!isFinishing()) Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
    }

    private static String flag(boolean value) {
        return value ? "✓ " : "　";
    }

    static String labelFor(String url) {
        if (url == null) return "链接";
        String u = url.toLowerCase(Locale.ROOT);
        if (u.contains("pan.baidu.com") || u.contains("yun.baidu.com")) return "百度网盘";
        if (u.contains("pan.quark.cn")) return "夸克网盘";
        if (u.contains("pan.xunlei.com")) return "迅雷云盘";
        if (u.contains("aliyundrive") || u.contains("alipan.com")) return "阿里云盘";
        if (u.contains("123pan") || u.contains("123684") || u.contains("123865")) return "123云盘";
        if (u.contains("cloud.189.cn")) return "天翼云盘";
        if (u.contains("caiyun.139.com")) return "移动云盘";
        if (u.startsWith("http")) return "网页链接";
        return "二维码文本";
    }

    static String pwdOf(String url) {
        if (url == null) return null;
        try {
            String pwd = Uri.parse(url).getQueryParameter("pwd");
            if (!TextUtils.isEmpty(pwd)) return pwd;
        } catch (Exception ignored) {
        }
        int index = url.indexOf("pwd=");
        if (index >= 0) {
            String value = url.substring(index + 4);
            int amp = value.indexOf('&');
            if (amp >= 0) value = value.substring(0, amp);
            if (!value.isEmpty()) return value;
        }
        return null;
    }

    static String jsString(String value) {
        if (value == null) return "\"\"";
        StringBuilder sb = new StringBuilder("\"");
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '"':
                    sb.append("\\\"");
                    break;
                case '\\':
                    sb.append("\\\\");
                    break;
                case '\n':
                    sb.append("\\n");
                    break;
                case '\r':
                    sb.append("\\r");
                    break;
                case '\t':
                    sb.append("\\t");
                    break;
                default:
                    if (c < 0x20 || c > 0x7e) {
                        sb.append(String.format(Locale.US, "\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
            }
        }
        return sb.append('"').toString();
    }
}
