package com.winlator.display;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import com.winlator.core.UnitUtils;

/** 桌面壳与移动启动器共用的应用图标容器：位图/矢量图标优先，缺失时按类别绘制瓷贴。 */
public class AppIconView extends FrameLayout {
    private final ImageView imageView;
    private final TextView letterView;
    private AppDescriptor boundApp;

    public AppIconView(Context context) {
        super(context);
        setClickable(false);
        setFocusable(false);

        imageView = new ImageView(context);
        imageView.setScaleType(ImageView.ScaleType.FIT_CENTER);
        int padding = (int)UnitUtils.dpToPx(6);
        imageView.setPadding(padding, padding, padding, padding);
        addView(imageView, new FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        letterView = new TextView(context);
        letterView.setGravity(Gravity.CENTER);
        letterView.setTypeface(Typeface.DEFAULT_BOLD);
        letterView.setTextColor(Color.WHITE);
        letterView.setTextSize(17);
        addView(letterView, new FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
    }

    public void setApp(AppDescriptor app, AppDirectory directory, int sizeDp, boolean async) {
        boundApp = app;
        imageView.setImageBitmap(null);
        letterView.setVisibility(GONE);

        if (app == null) {
            setTileColor(0xFF455A64, 0xFF78909C);
            return;
        }

        if (app.resolvedIcon != null) {
            setBitmap(app.resolvedIcon);
            return;
        }
        if (app.iconResId != 0) {
            imageView.setImageResource(app.iconResId);
            setTileColor(0x1AFFFFFF, 0x1AFFFFFF);
            return;
        }

        char initial = firstInitial(app.name);
        letterView.setText(String.valueOf(initial));
        letterView.setVisibility(VISIBLE);
        applyCategoryColors(app);

        if (async && app.hasExecutable()) {
            AppIconProvider.resolveAsync(directory, app, 128, bitmap -> {
                if (boundApp != null && boundApp.appId != null && boundApp.appId.equals(app.appId) && bitmap != null) {
                    setBitmap(bitmap);
                }
            });
        }
    }

    public void setPreview(Bitmap preview) {
        if (preview != null) setBitmap(preview);
    }

    private void setBitmap(Bitmap bitmap) {
        imageView.setImageBitmap(bitmap);
        letterView.setVisibility(GONE);
        setTileColor(0x1AFFFFFF, 0x1AFFFFFF);
    }

    private void applyCategoryColors(AppDescriptor app) {
        if (app.isSystem()) {
            setTileColor(0xFF3D7BEF, 0xFF22B8A8);
        }
        else if (app.isBuiltin()) {
            setTileColor(0xFF6C5CE7, 0xFF9B7BF0);
        }
        else if (app.kind == AppDescriptor.Kind.DYNAMIC) {
            setTileColor(0xFF795548, 0xFFA1887F);
        }
        else {
            setTileColor(0xFF455A64, 0xFF78909C);
        }
    }

    private void setTileColor(int startColor, int endColor) {
        GradientDrawable drawable = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{startColor, endColor});
        drawable.setCornerRadius(ShellTokens.dp(ShellTokens.TILE_RADIUS_DP));
        setBackground(drawable);
    }

    private static char firstInitial(String name) {
        if (name == null || name.trim().isEmpty()) return '●';
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (Character.isLetterOrDigit(c)) return Character.toUpperCase(c);
        }
        return name.trim().charAt(0);
    }
}
