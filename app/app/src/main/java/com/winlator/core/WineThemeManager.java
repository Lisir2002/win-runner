package com.winlator.core;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;

import com.winlator.win32.MSBitmap;
import com.winlator.xenvironment.RootFS;
import com.winlator.xserver.ScreenInfo;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.IOException;

/**
 * Wine 侧外观：Windows 11 深浅配色、按虚拟分辨率生成的壁纸、DPI（LogPixels）联动，
 * 以及可选的 uxtheme 视觉样式（.msstyles）注册。找不到可用主题文件时降级为配色 + 壁纸 + 字体。
 */
public abstract class WineThemeManager {
    public enum Theme {LIGHT, DARK}
    public enum BackgroundType {IMAGE, COLOR}
    public static final String DEFAULT_DESKTOP_THEME = Theme.LIGHT+","+BackgroundType.IMAGE+",#0277bd";
    public static final String DEFAULT_WALLPAPER_ID = "w11";
    public static final String WIN11_WALLPAPER_ASSET = "wallpapers/w11_dark.jpg";

    private static final String KEY_THEME_MANAGER = "Software\\Microsoft\\Windows\\CurrentVersion\\ThemeManager";
    private static final String KEY_PERSONALIZE = "Software\\Microsoft\\Windows\\CurrentVersion\\Themes\\Personalize";

    /** 配色项顺序与注册表 Control Panel\Colors 键一致。 */
    private static final String[][] WIN11_COLORS = {
        {"Scrollbar", "243 243 243", "43 43 43"},
        {"Background", "243 243 243", "32 32 32"},
        {"ActiveTitle", "243 243 243", "32 32 32"},
        {"InactiveTitle", "243 243 243", "32 32 32"},
        {"Menu", "249 249 249", "43 43 43"},
        {"Window", "255 255 255", "32 32 32"},
        {"WindowFrame", "204 204 204", "24 24 24"},
        {"MenuText", "27 27 27", "255 255 255"},
        {"WindowText", "27 27 27", "255 255 255"},
        {"TitleText", "27 27 27", "255 255 255"},
        {"ActiveBorder", "240 240 240", "43 43 43"},
        {"InactiveBorder", "240 240 240", "43 43 43"},
        {"AppWorkSpace", "243 243 243", "32 32 32"},
        {"Hilight", "0 95 184", "76 141 255"},
        {"HilightText", "255 255 255", "255 255 255"},
        {"ButtonFace", "249 249 249", "43 43 43"},
        {"ButtonShadow", "204 204 204", "24 24 24"},
        {"GrayText", "117 117 117", "130 130 130"},
        {"ButtonText", "27 27 27", "255 255 255"},
        {"InactiveTitleText", "95 95 95", "170 170 170"},
        {"ButtonHilight", "255 255 255", "60 60 60"},
        {"ButtonDkShadow", "160 160 160", "0 0 0"},
        {"ButtonLight", "255 255 255", "60 60 60"},
        {"InfoText", "27 27 27", "255 255 255"},
        {"InfoWindow", "255 255 255", "43 43 43"},
        {"ButtonAlternateFace", "243 243 243", "43 43 43"},
        {"HotTrackingColor", "0 95 184", "76 141 255"},
        {"GradientActiveTitle", "243 243 243", "32 32 32"},
        {"GradientInactiveTitle", "243 243 243", "32 32 32"},
        {"MenuHilight", "204 232 255", "45 83 145"},
        {"MenuBar", "243 243 243", "32 32 32"},
    };

    public static class ThemeInfo {
        public final Theme theme;
        public final BackgroundType backgroundType;
        public final int backgroundColor;
        public final String wallpaperId;

        public ThemeInfo(String value) {
            String[] values = (value == null || value.isEmpty() ? DEFAULT_DESKTOP_THEME : value).split(",");
            theme = Theme.valueOf(values[0]);

            if (values.length < 3) {
                backgroundColor = Color.parseColor(values[1]);
                backgroundType = BackgroundType.IMAGE;
            }
            else {
                backgroundType = BackgroundType.valueOf(values[1]);
                backgroundColor = Color.parseColor(values[2]);
            }

            String wallpaper = null;
            if (values.length >= 4) {
                String token = values[3];
                if (token.equals("0") || token.equals("w11") || token.startsWith("wallpaper-") || token.equals("user-wallpaper")) {
                    wallpaper = token;
                }
                else if (token.matches("\\d+")) {
                    wallpaper = "user-wallpaper";
                }
            }
            if (wallpaper == null || wallpaper.equals("0")) wallpaperId = DEFAULT_WALLPAPER_ID;
            else if (wallpaper.equals("wallpaper-1")) wallpaperId = DEFAULT_WALLPAPER_ID;
            else wallpaperId = wallpaper;
        }
    }

    public static void apply(Context context, ThemeInfo themeInfo, ScreenInfo screenInfo) {
        apply(context, themeInfo, screenInfo, 96);
    }

    public static void apply(Context context, ThemeInfo themeInfo, ScreenInfo screenInfo, int dpi) {
        File rootDir = RootFS.find(context).getRootDir();
        File userRegFile = new File(rootDir, RootFS.WINEPREFIX+"/user.reg");
        String background = Color.red(themeInfo.backgroundColor)+" "+Color.green(themeInfo.backgroundColor)+" "+Color.blue(themeInfo.backgroundColor);

        if (themeInfo.backgroundType == BackgroundType.IMAGE) createWallpaperBMPFile(context, themeInfo.wallpaperId, screenInfo);

        try (WineRegistryEditor registryEditor = new WineRegistryEditor(userRegFile)) {
            if (themeInfo.backgroundType == BackgroundType.IMAGE) {
                registryEditor.setStringValue("Control Panel\\Desktop", "Wallpaper", RootFS.getDosUserCachePath()+"\\wallpaper.bmp");
                registryEditor.setStringValue("Control Panel\\Desktop", "TileWallpaper", "0");
                registryEditor.setStringValue("Control Panel\\Desktop", "WallpaperStyle", "2");
            }
            else {
                registryEditor.removeValue("Control Panel\\Desktop", "Wallpaper");
            }

            registryEditor.setDwordValue("Control Panel\\Desktop", "LogPixels", dpi);
            applyWindowMetrics(registryEditor, dpi);

            int column = themeInfo.theme == Theme.LIGHT ? 1 : 2;
            for (String[] item : WIN11_COLORS) {
                String color = item[0].equals("Background") ? background : item[column];
                registryEditor.setStringValue("Control Panel\\Colors", item[0], color);
            }

            applyVisualStyle(context, rootDir, themeInfo.theme, registryEditor);
        }
    }

    public static String[][] getWin11Colors() {
        return WIN11_COLORS;
    }

    /**
     * 按派生 DPI 联动标题栏与标题按钮尺寸（Win11 基准：32px 标题栏、46px 按钮，注册表单位为 twip）。
     * Wine 通过 Control Panel\Desktop\WindowMetrics 读取这些系统度量。
     */
    private static void applyWindowMetrics(WineRegistryEditor registryEditor, int dpi) {
        float scale = Math.max(0.5f, dpi / 96f);
        int captionPx = Math.round(32f * scale);
        int smallCaptionPx = Math.round(23f * scale);
        int captionButtonPx = Math.round(46f * scale);
        String key = "Control Panel\\Desktop\\WindowMetrics";
        registryEditor.setStringValue(key, "CaptionHeight", String.valueOf(-captionPx * 15));
        registryEditor.setStringValue(key, "SmCaptionHeight", String.valueOf(-smallCaptionPx * 15));
        registryEditor.setStringValue(key, "CaptionWidth", String.valueOf(-captionButtonPx * 15));
        registryEditor.setStringValue(key, "SmCaptionWidth", String.valueOf(-Math.round(23f * scale) * 15));
    }

    /**
     * 优先启用随包的 uxtheme 视觉样式；没有匹配的 .msstyles 时关闭主题样式，
     * 仅保留配色、壁纸与字体方案。
     */
    private static void applyVisualStyle(Context context, File rootDir, Theme theme, WineRegistryEditor registryEditor) {
        registryEditor.setDwordValue(KEY_PERSONALIZE, "AppsUseLightTheme", theme == Theme.LIGHT ? 1 : 0);
        registryEditor.setDwordValue(KEY_PERSONALIZE, "SystemUsesLightTheme", theme == Theme.LIGHT ? 1 : 0);

        String assetPath = findVisualStyleAsset(context, theme);
        if (assetPath == null) {
            registryEditor.setStringValue(KEY_THEME_MANAGER, "ThemeActive", "0");
            registryEditor.removeValue(KEY_THEME_MANAGER, "DllName");
            registryEditor.removeValue(KEY_THEME_MANAGER, "ColorName");
            registryEditor.removeValue(KEY_THEME_MANAGER, "SizeName");
            return;
        }

        String fileName = assetPath.substring(assetPath.lastIndexOf('/') + 1);
        String folderName = "WinRunner" + theme.name();
        File destDir = new File(rootDir, RootFS.WINEPREFIX + "/drive_c/windows/Resources/Themes/" + folderName);
        File destFile = new File(destDir, fileName);
        if (!destFile.exists()) FileUtils.copy(context, assetPath, destFile);
        if (!destFile.isFile()) {
            registryEditor.setStringValue(KEY_THEME_MANAGER, "ThemeActive", "0");
            registryEditor.removeValue(KEY_THEME_MANAGER, "DllName");
            return;
        }
        registryEditor.setStringValue(KEY_THEME_MANAGER, "ThemeActive", "1");
        registryEditor.setStringValue(KEY_THEME_MANAGER, "DllName",
                "C:\\windows\\Resources\\Themes\\" + folderName + "\\" + fileName);
        registryEditor.setStringValue(KEY_THEME_MANAGER, "ColorName", "NormalColor");
        registryEditor.setStringValue(KEY_THEME_MANAGER, "SizeName", "NormalSize");
    }

    /** 在 assets/themes 下查找匹配明暗主题的 .msstyles 文件，路径形如 themes/<theme>/<name>.msstyles 或 themes/<name>.msstyles。 */
    private static String findVisualStyleAsset(Context context, Theme theme) {
        String themeName = theme == Theme.DARK ? "dark" : "light";
        try {
            String[] entries = context.getAssets().list("themes");
            if (entries == null) return null;
            for (String entry : entries) {
                String lower = entry.toLowerCase(java.util.Locale.ROOT);
                if (lower.endsWith(".msstyles")) {
                    boolean isDark = lower.contains("dark");
                    if ((theme == Theme.DARK) == isDark) return "themes/" + entry;
                }
                else if (lower.equals(themeName)) {
                    String[] files = context.getAssets().list("themes/" + entry);
                    if (files != null) {
                        for (String file : files) {
                            if (file.toLowerCase(java.util.Locale.ROOT).endsWith(".msstyles")) return "themes/" + entry + "/" + file;
                        }
                    }
                }
            }
        }
        catch (IOException ignored) {}
        return null;
    }

    private static void createWallpaperBMPFile(Context context, String wallpaperId, ScreenInfo screenInfo) {
        int outputWidth = Math.max(2, screenInfo.width);
        int outputHeight = Math.max(2, screenInfo.height);

        Bitmap outputBitmap = Bitmap.createBitmap(outputWidth, outputHeight, Bitmap.Config.ARGB_8888);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        Canvas canvas = new Canvas(outputBitmap);
        paint.setStyle(Paint.Style.FILL);

        File userWallpaperFile = getUserWallpaperFile(context);
        if (wallpaperId.equals("user-wallpaper") && userWallpaperFile.isFile()) {
            Bitmap image = BitmapFactory.decodeFile(userWallpaperFile.getPath());
            if (image != null) {
                drawCenterCrop(canvas, image, outputWidth, outputHeight, paint);
                image.recycle();
            }
        }
        else if (wallpaperId.equals(DEFAULT_WALLPAPER_ID)) {
            BitmapFactory.Options options = new BitmapFactory.Options();
            int maxSourceEdge = 2560;
            options.inSampleSize = 1;
            Bitmap image = ImageUtils.getBitmapFromAsset(context, WIN11_WALLPAPER_ASSET, options);
            if (image != null) {
                while (Math.max(image.getWidth(), image.getHeight()) / options.inSampleSize > maxSourceEdge && options.inSampleSize <= 4) {
                    options.inSampleSize *= 2;
                    Bitmap smaller = ImageUtils.getBitmapFromAsset(context, WIN11_WALLPAPER_ASSET, options);
                    if (smaller == null) break;
                    image.recycle();
                    image = smaller;
                }
                drawCenterCrop(canvas, image, outputWidth, outputHeight, paint);
                image.recycle();
            }
        }
        else if (wallpaperId.startsWith("wallpaper-")) {
            String wallpaperDir = "wallpapers/"+wallpaperId;
            JSONObject config;
            try {
                config = new JSONObject(FileUtils.readString(context, wallpaperDir+"/config.json"));
            }
            catch (JSONException e) {
                config = null;
            }

            if (config != null) {
                int primaryColor = Color.parseColor(config.optString("primaryColor", "#ffffff"));
                int secondaryColor = Color.parseColor(config.optString("secondaryColor", "#ffffff"));
                String orientation = config.optString("orientation", "none");
                float scale = (float)config.optDouble("scale", 1.0);
                Bitmap wallpaperBitmap = ImageUtils.getBitmapFromAsset(context, wallpaperDir+"/image.png");

                if (orientation.equals("horizontal")) {
                    paint.setColor(primaryColor);
                    canvas.drawRect(0, 0, outputWidth * 0.5f, outputHeight, paint);
                    paint.setColor(secondaryColor);
                    canvas.drawRect(outputWidth * 0.5f, 0, outputWidth, outputHeight, paint);
                }
                else if (orientation.equals("vertical")) {
                    paint.setColor(primaryColor);
                    canvas.drawRect(0, 0, outputWidth, outputHeight * 0.5f, paint);
                    paint.setColor(secondaryColor);
                    canvas.drawRect(0, outputHeight * 0.5f, outputWidth, outputHeight, paint);
                }

                if (wallpaperBitmap != null) {
                    float targetSize = outputHeight * scale;
                    float centerX = (outputWidth - targetSize) * 0.5f;
                    float centerY = (outputHeight - targetSize) * 0.5f;
                    Rect srcRect = new Rect(0, 0, wallpaperBitmap.getWidth(), wallpaperBitmap.getHeight());
                    RectF dstRect = new RectF(centerX, centerY, centerX + targetSize, centerY + targetSize);
                    canvas.drawBitmap(wallpaperBitmap, srcRect, dstRect, paint);
                }
            }
        }

        RootFS rootFS = RootFS.find(context);
        File wallpaperFile = new File(rootFS.getRootDir(), RootFS.USER_CACHE_PATH +"/wallpaper.bmp");
        MSBitmap.create(outputBitmap, wallpaperFile);
        outputBitmap.recycle();
    }

    private static void drawCenterCrop(Canvas canvas, Bitmap image, int outputWidth, int outputHeight, Paint paint) {
        int srcWidth = image.getWidth();
        int srcHeight = image.getHeight();
        if (srcWidth <= 0 || srcHeight <= 0) return;
        float srcRatio = (float)srcWidth / srcHeight;
        float dstRatio = (float)outputWidth / outputHeight;
        Rect src;
        if (srcRatio > dstRatio) {
            int cropWidth = Math.round(srcHeight * dstRatio);
            int left = (srcWidth - cropWidth) / 2;
            src = new Rect(left, 0, left + cropWidth, srcHeight);
        }
        else {
            int cropHeight = Math.round(srcWidth / dstRatio);
            int top = (srcHeight - cropHeight) / 2;
            src = new Rect(0, top, srcWidth, top + cropHeight);
        }
        Rect dst = new Rect(0, 0, outputWidth, outputHeight);
        canvas.drawBitmap(image, src, dst, paint);
    }

    public static File getUserWallpaperFile(Context context) {
        return new File(RootFS.find(context).getRootDir(), RootFS.USER_CONFIG_PATH +"/user-wallpaper.png");
    }
}