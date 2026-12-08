package com.storystudio.board;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;

import java.io.File;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class ImageCache {

    public interface Callback {
        void onLoaded(String key, Bitmap bmp);
    }

    private static final int MAX_MEM_KB = (int) (Runtime.getRuntime().maxMemory() / 1024);
    private static final int CACHE_SIZE_KB = Math.max(8192, Math.min(49152, MAX_MEM_KB / 8));

    private final LruCache<String, Bitmap> cache = new LruCache<String, Bitmap>(CACHE_SIZE_KB) {
        @Override
        protected int sizeOf(String key, Bitmap value) {
            return value.getByteCount() / 1024;
        }
    };

    private final Set<String> inFlight = Collections.synchronizedSet(new HashSet<>());
    private final ExecutorService pool = Executors.newFixedThreadPool(3);
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    public Bitmap getCached(String absPath, int reqWidth) {
        if (absPath == null || absPath.isEmpty()) return null;
        return cache.get(absPath + "@" + reqWidth);
    }

    public void loadAsync(String absPath, int reqWidth, int reqHeight, Callback cb) {
        if (absPath == null || absPath.isEmpty()) return;
        final String key = absPath + "@" + reqWidth;
        Bitmap hit = cache.get(key);
        if (hit != null && !hit.isRecycled()) {
            if (cb != null) cb.onLoaded(key, hit);
            return;
        }
        if (!inFlight.add(key)) return;
        pool.execute(() -> {
            Bitmap decoded = decodeSampled(absPath, reqWidth, reqHeight);
            inFlight.remove(key);
            if (decoded != null) {
                cache.put(key, decoded);
                if (cb != null) {
                    mainHandler.post(() -> cb.onLoaded(key, decoded));
                }
            }
        });
    }

    public static Bitmap decodeSampled(String path, int reqWidth, int reqHeight) {
        try {
            File f = new File(path);
            if (!f.exists() || !f.isFile()) return null;
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(path, opts);
            if (opts.outWidth <= 0 || opts.outHeight <= 0) return null;

            int inSample = 1;
            int halfH = opts.outHeight / 2;
            int halfW = opts.outWidth / 2;
            while ((halfH / inSample) >= reqHeight && (halfW / inSample) >= reqWidth) {
                inSample *= 2;
            }
            opts.inSampleSize = inSample;
            opts.inJustDecodeBounds = false;
            opts.inPreferredConfig = Bitmap.Config.RGB_565;
            if (path.toLowerCase().endsWith(".png") || path.toLowerCase().endsWith(".webp")) {
                opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
            }
            return BitmapFactory.decodeFile(path, opts);
        } catch (Throwable t) {
            return null;
        }
    }
}
