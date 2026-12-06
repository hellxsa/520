package com.gamer520.app;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.BinaryBitmap;
import com.google.zxing.DecodeHintType;
import com.google.zxing.LuminanceSource;
import com.google.zxing.MultiFormatReader;
import com.google.zxing.RGBLuminanceSource;
import com.google.zxing.Result;
import com.google.zxing.common.HybridBinarizer;

import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * QR decoding.
 *
 * Two paths:
 *  1. The download page renders QR codes through api.qrserver.com, where the target
 *     link sits in the image URL itself (`?data=<url>`). That is decoded instantly,
 *     without downloading anything.
 *  2. Any other image is downloaded once and decoded locally with ZXing.
 */
public final class QrDecoder {

    private static final String TAG = "G520Qr";
    private static final int MAX_BYTES = 4 * 1024 * 1024;
    private static final int TIMEOUT = 12000;

    private static final ExecutorService POOL = Executors.newFixedThreadPool(3);
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private static final Map<String, String> CACHE = Collections.synchronizedMap(
            new LinkedHashMap<String, String>(64, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, String> eldest) {
                    return size() > 200;
                }
            });

    public interface Callback {
        void onResult(String text);
    }

    private QrDecoder() {
    }

    public static String cached(String imageUrl) {
        return CACHE.get(imageUrl);
    }

    public static void putCache(String imageUrl, String text) {
        if (imageUrl != null && text != null) CACHE.put(imageUrl, text);
    }

    /**
     * Fast path: many QR services put the payload in the request URL.
     * Returns null when the URL is not a known QR service.
     */
    public static String fromProviderUrl(String src) {
        if (src == null) return null;
        String lower = src.toLowerCase(Locale.ROOT);
        try {
            Uri uri = Uri.parse(src);
            String data = null;
            if (lower.contains("qrserver.com")) {
                data = uri.getQueryParameter("data");
            } else if (lower.contains("chart.googleapis.com")) {
                data = uri.getQueryParameter("chl");
            } else if (lower.contains("quickchart.io")) {
                data = uri.getQueryParameter("text");
            } else if (lower.contains("goqr.me")) {
                data = uri.getQueryParameter("data");
            }
            if (data != null && !data.trim().isEmpty()) {
                return data.trim();
            }
        } catch (Exception e) {
            Log.d(TAG, "provider parse failed: " + e);
        }
        return null;
    }

    /** Decode an image URL; {@code callback} always runs on the main thread. */
    public static void decodeAsync(final String imageUrl, final String referer,
                                   final int generation, final GenerationCallback callback) {
        final String hit = CACHE.get(imageUrl);
        if (hit != null) {
            callback.onDone(generation, hit);
            return;
        }
        POOL.execute(new Runnable() {
            @Override
            public void run() {
                String text = null;
                try {
                    byte[] data = Net.get(imageUrl, referer, MAX_BYTES, TIMEOUT);
                    text = decodeBytes(data);
                } catch (Exception e) {
                    Log.d(TAG, "decode failed " + imageUrl + " -> " + e.getMessage());
                }
                if (text != null) {
                    text = text.trim();
                    CACHE.put(imageUrl, text);
                }
                final String result = (text == null || text.isEmpty()) ? null : text;
                MAIN.post(new Runnable() {
                    @Override
                    public void run() {
                        callback.onDone(generation, result);
                    }
                });
            }
        });
    }

    public interface GenerationCallback {
        void onDone(int generation, String text);
    }

    public static String decodeBytes(byte[] data) {
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(data, 0, data.length, options);
        if (options.outWidth <= 0 || options.outHeight <= 0) return null;

        int sample = 1;
        while (options.outWidth / sample > 900 || options.outHeight / sample > 900) {
            sample *= 2;
        }
        options.inJustDecodeBounds = false;
        options.inSampleSize = sample;
        options.inPreferredConfig = Bitmap.Config.ARGB_8888;

        Bitmap bitmap = BitmapFactory.decodeByteArray(data, 0, data.length, options);
        if (bitmap == null) return null;
        try {
            return decodeBitmap(bitmap);
        } finally {
            bitmap.recycle();
        }
    }

    public static String decodeBitmap(Bitmap bitmap) {
        String text = scan(bitmap, false);
        if (text == null) text = scan(bitmap, true);
        if (text != null) return text;

        int[] angles = new int[]{90, 180, 270};
        for (int angle : angles) {
            Bitmap rotated = rotate(bitmap, angle);
            if (rotated == null || rotated == bitmap) continue;
            try {
                text = scan(rotated, false);
                if (text == null) text = scan(rotated, true);
                if (text != null) return text;
            } finally {
                if (rotated != bitmap) rotated.recycle();
            }
        }
        return null;
    }

    private static Bitmap rotate(Bitmap source, int degrees) {
        try {
            Matrix matrix = new Matrix();
            matrix.postRotate(degrees);
            return Bitmap.createBitmap(source, 0, 0, source.getWidth(), source.getHeight(), matrix, true);
        } catch (Exception e) {
            return null;
        }
    }

    private static String scan(Bitmap bitmap, boolean inverted) {
        int width = bitmap.getWidth();
        int height = bitmap.getHeight();
        if (width < 20 || height < 20) return null;

        int[] pixels = new int[width * height];
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height);
        if (inverted) {
            for (int i = 0; i < pixels.length; i++) {
                pixels[i] = pixels[i] ^ 0x00FFFFFF;
            }
        }

        LuminanceSource source = new RGBLuminanceSource(width, height, pixels);
        BinaryBitmap binary = new BinaryBitmap(new HybridBinarizer(source));

        Map<DecodeHintType, Object> hints = new HashMap<>();
        hints.put(DecodeHintType.POSSIBLE_FORMATS, Collections.singletonList(BarcodeFormat.QR_CODE));
        hints.put(DecodeHintType.TRY_HARDER, Boolean.TRUE);
        hints.put(DecodeHintType.CHARACTER_SET, "UTF-8");

        MultiFormatReader reader = new MultiFormatReader();
        reader.setHints(hints);
        try {
            Result result = reader.decodeWithState(binary);
            if (result != null && result.getText() != null) return result.getText();
        } catch (Exception ignored) {
            // NotFoundException is the normal "this is not a QR code" path.
        } finally {
            reader.reset();
        }
        return null;
    }
}
