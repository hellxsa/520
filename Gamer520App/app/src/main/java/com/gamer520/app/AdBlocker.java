package com.gamer520.app;

import android.content.Context;
import android.net.Uri;
import android.util.Log;
import android.webkit.WebResourceResponse;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Network level ad / tracker blocking.
 *
 * Rules live in assets/blocklist.txt:
 *   example.com        -> block host and all sub-domains
 *   *adsbygoogle*      -> block any URL containing the fragment
 *   @@gamer520.com     -> always allow (wins over every other rule)
 */
public final class AdBlocker {

    private static final String TAG = "G520AdBlock";
    private static final String ASSET = "blocklist.txt";

    private static volatile AdBlocker instance;

    private final Set<String> hosts = new HashSet<>();
    private final List<String> patterns = new ArrayList<>();
    private final Set<String> allowedHosts = new HashSet<>();
    private final AtomicInteger blocked = new AtomicInteger();
    private final AtomicInteger checked = new AtomicInteger();
    private volatile boolean ready;

    private AdBlocker() {
        // The site itself must never be blocked, even if a rule matches.
        allowedHosts.add("gamer520.com");
        allowedHosts.add("gamers520.com");
        allowedHosts.add("qrserver.com");
    }

    public static AdBlocker get() {
        AdBlocker local = instance;
        if (local == null) {
            synchronized (AdBlocker.class) {
                local = instance;
                if (local == null) {
                    local = new AdBlocker();
                    instance = local;
                }
            }
        }
        return local;
    }

    public void init(Context context) {
        if (ready) return;
        synchronized (this) {
            if (ready) return;
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                    context.getAssets().open(ASSET), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    line = line.trim();
                    if (line.isEmpty() || line.startsWith("#")) continue;
                    if (line.startsWith("@@")) {
                        allowedHosts.add(normalizeHost(line.substring(2)));
                    } else if (line.startsWith("*")) {
                        String p = line.replace("*", "").trim().toLowerCase(Locale.ROOT);
                        if (!p.isEmpty()) patterns.add(p);
                    } else {
                        hosts.add(normalizeHost(line));
                    }
                }
                ready = true;
                Log.i(TAG, "rules: " + hosts.size() + " hosts, " + patterns.size() + " patterns");
            } catch (Exception e) {
                ready = true;
                Log.w(TAG, "blocklist load failed", e);
            }
        }
    }

    private static String normalizeHost(String raw) {
        String value = raw.trim().toLowerCase(Locale.ROOT);
        if (value.startsWith("http://")) value = value.substring(7);
        if (value.startsWith("https://")) value = value.substring(8);
        int slash = value.indexOf('/');
        if (slash >= 0) value = value.substring(0, slash);
        if (value.startsWith("www.")) value = value.substring(4);
        return value;
    }

    /** Safe to call from the WebView IO thread. */
    public boolean isBlocked(String url) {
        if (!ready || url == null) return false;
        String lower = url.toLowerCase(Locale.ROOT);
        if (!lower.startsWith("http")) return false;

        checked.incrementAndGet();
        String host;
        try {
            host = Uri.parse(url).getHost();
        } catch (Exception e) {
            return false;
        }
        if (host == null) return false;
        host = host.toLowerCase(Locale.ROOT);

        for (String allow : allowedHosts) {
            if (host.equals(allow) || host.endsWith("." + allow)) return false;
        }

        for (String rule : hosts) {
            if (host.equals(rule) || host.endsWith("." + rule)) return true;
        }
        for (String pattern : patterns) {
            if (lower.contains(pattern)) return true;
        }
        return false;
    }

    public void countBlocked() {
        blocked.incrementAndGet();
    }

    public int blockedCount() {
        return blocked.get();
    }

    public int checkedCount() {
        return checked.get();
    }

    public void resetStats() {
        blocked.set(0);
        checked.set(0);
    }

    public static WebResourceResponse emptyResponse() {
        return new WebResourceResponse("text/plain", "utf-8",
                new ByteArrayInputStream(new byte[0]));
    }
}
