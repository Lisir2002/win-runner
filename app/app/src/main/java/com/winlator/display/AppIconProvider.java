package com.winlator.display;

import android.graphics.Bitmap;
import android.os.Handler;
import android.os.Looper;

import com.winlator.win32.PEParser;

import java.io.File;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** 应用位图图标加载：优先读取快捷方式指定的 PE/DLL 图标，失败时回退到目标 exe 资源。 */
public abstract class AppIconProvider {
    private static final ExecutorService executor = Executors.newSingleThreadExecutor();
    private static final Handler mainHandler = new Handler(Looper.getMainLooper());

    public interface Callback {
        void onResolved(Bitmap bitmap);
    }

    public static void resolveAsync(AppDirectory directory, AppDescriptor app, int targetPx, Callback callback) {
        if (directory == null || app == null) return;
        if (app.resolvedIcon != null) {
            callback.onResolved(app.resolvedIcon);
            return;
        }
        if (app.iconLoading) return;
        app.iconLoading = true;
        executor.execute(() -> {
            Bitmap bitmap = resolveSync(directory, app, targetPx);
            mainHandler.post(() -> {
                app.iconLoading = false;
                if (callback != null) callback.onResolved(bitmap);
            });
        });
    }

    public static Bitmap resolveSync(AppDirectory directory, AppDescriptor app, int targetPx) {
        if (directory == null || app == null) return null;
        File iconFile = directory.resolveIconHostFile(app);
        if (iconFile == null || !iconFile.isFile()) return null;

        Bitmap bitmap = null;
        if (app.iconIndex >= 0) bitmap = PEParser.extractIcon(iconFile, app.iconIndex);
        if (bitmap == null) bitmap = PEParser.extractIcon(iconFile);
        if (bitmap == null && !app.iconPath.isEmpty()) {
            File executableFile = directory.resolveHostFile(app.executable);
            if (executableFile != null && executableFile.isFile() && !executableFile.equals(iconFile)) {
                bitmap = PEParser.extractIcon(executableFile);
            }
        }
        bitmap = normalizeSize(bitmap, targetPx);
        app.resolvedIcon = bitmap;
        return bitmap;
    }

    private static Bitmap normalizeSize(Bitmap bitmap, int targetPx) {
        if (bitmap == null || targetPx <= 0) return bitmap;
        int width = bitmap.getWidth();
        int height = bitmap.getHeight();
        if (width <= targetPx && height <= targetPx) return bitmap;
        float scale = Math.min((float) targetPx / width, (float) targetPx / height);
        int newWidth = Math.max(1, Math.round(width * scale));
        int newHeight = Math.max(1, Math.round(height * scale));
        Bitmap scaled = Bitmap.createScaledBitmap(bitmap, newWidth, newHeight, true);
        if (scaled != bitmap) bitmap.recycle();
        return scaled;
    }
}
