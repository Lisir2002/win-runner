package com.winlator.display;

import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;

import com.winlator.core.UnitUtils;

/** 桌面壳与移动端启动器共用的视觉尺寸和颜色。 */
final class ShellTokens {
    static final int BAR_HEIGHT_DP = 48;
    static final int TASK_HEIGHT_DP = 36;
    static final int TASK_RADIUS_DP = 10;
    static final int PANEL_RADIUS_DP = 16;
    static final int TILE_RADIUS_DP = 12;
    static final int ICON_DESKTOP_DP = 44;
    static final int ICON_TASKBAR_DP = 24;
    static final int SPACE_4 = 4;
    static final int SPACE_8 = 8;
    static final int SPACE_12 = 12;
    static final int SPACE_16 = 16;

    static final int BAR = 0xCC1B222B;
    static final int BAR_SOLID = 0xFF1B222B;
    static final int HOVER = 0x1FFFFFFF;
    static final int ACTIVE = 0x553F6FA0;
    static final int ACTIVE_STRONG = 0x663F6FA0;
    static final int INACTIVE = 0x332F3A45;
    static final int INDICATOR = 0xFF6EA8FE;
    static final int TEXT_PRIMARY = Color.WHITE;
    static final int TEXT_SECONDARY = 0xFFB8C2CC;
    static final int TEXT_DISABLED = 0xFF7A8794;
    static final int ACCENT = 0xFF4C8DFF;
    static final int DANGER = 0xFFE5484D;
    static final int DIVIDER = 0x33FFFFFF;
    static final int INPUT_BG = 0xFF232A31;
    static final int CARD_BG = 0xFF1E242B;

    private ShellTokens() {}

    static float dp(float value) {
        return UnitUtils.dpToPx(value);
    }

    static GradientDrawable rounded(int color, float radiusDp) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setCornerRadius(dp(radiusDp));
        drawable.setColor(color);
        return drawable;
    }
}
