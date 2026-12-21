package com.winlator.display;

/**
 * 触控板轻点、双击与双击拖动的判定规则。纯逻辑实现，不依赖 Android 视图，便于单元测试。
 *
 * <p>手势约定对齐桌面远程桌面客户端的鼠标指针模式：单指轻点=左键单击；
 * 快速第二下轻点=左键双击；第二下按住并移动=按住左键拖动（窗口标题栏、图标、选区等）。</p>
 */
public final class TapGestureRules {
    private TapGestureRules() {}

    /** 第二下轻点是否成立：距第一下抬起足够近，且落点不远离第一下。 */
    public static boolean isSecondTap(long now, long lastTapTime, float x, float y, int lastTapX, int lastTapY) {
        return lastTapTime > 0
                && (now - lastTapTime) <= InputTokens.DOUBLE_TAP_MILLISECONDS
                && Math.hypot(x - lastTapX, y - lastTapY) < InputTokens.DOUBLE_TAP_DISTANCE;
    }

    /** 第二下按住且未移动时，补发左键按下的最晚时刻（相对第一下左键按下的时间）。 */
    public static long secondTapClickDeadline(long lastTapPressTime) {
        return lastTapPressTime + InputTokens.DOUBLE_TAP_CLICK_DECISION_MILLIS;
    }

    /** 位移是否仍在轻点容差内；容差内不移动指针，保证连续两次轻点的落点一致。 */
    public static boolean withinTapSlop(float travelDistance) {
        return travelDistance < InputTokens.MAX_TAP_TRAVEL_DISTANCE;
    }

    /** 拖动起手时指针需要偏移的水平距离（虚拟像素），超出 Wine 双击判定矩形半宽。 */
    public static int doubleClickEscapeOffset() {
        return InputTokens.WINE_DOUBLE_CLICK_ESCAPE_OFFSET;
    }

    /** 拖动起手的水平偏移：靠近右边界时向左逃离，否则向右；保证横纵坐标差都超出双击容差。 */
    public static int escapeDeltaX(int pointerX, int screenWidth) {
        int offset = InputTokens.WINE_DOUBLE_CLICK_ESCAPE_OFFSET;
        return pointerX + offset >= screenWidth ? -offset : offset;
    }

    /** 拖动起手的垂直偏移：靠近下边界时向上逃离，否则向下；幅度收窄以尽量留在标题栏内。 */
    public static int escapeDeltaY(int pointerY, int screenHeight) {
        int offset = Math.max(4, InputTokens.WINE_DOUBLE_CLICK_ESCAPE_OFFSET / 2);
        return pointerY + offset >= screenHeight ? -offset : offset;
    }

    /** 两个按下点的坐标差是否仍会被 Wine 识别为双击。 */
    public static boolean withinWineDoubleClickRect(int dx, int dy) {
        return Math.abs(dx) < InputTokens.WINE_DOUBLE_CLICK_HALF_WIDTH
                && Math.abs(dy) < InputTokens.WINE_DOUBLE_CLICK_HALF_WIDTH;
    }
}