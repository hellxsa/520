package com.gamer520.app;

import android.util.Log;
import android.webkit.JavascriptInterface;

/** JS -> Java bridge. All methods are called on a WebView worker thread. */
public class QrBridge {

    public interface Listener {
        void onScanRequest(String json);

        void onLongPress(String json);
    }

    private final Listener listener;

    public QrBridge(Listener listener) {
        this.listener = listener;
    }

    @JavascriptInterface
    public void scan(String json) {
        if (listener != null) listener.onScanRequest(json);
    }

    @JavascriptInterface
    public void longPress(String json) {
        if (listener != null) listener.onLongPress(json);
    }

    @JavascriptInterface
    public void log(String msg) {
        Log.d("G520JS", String.valueOf(msg));
    }
}
