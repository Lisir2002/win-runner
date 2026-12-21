package com.winlator.display;

/** 触控板、外接鼠标与顶部功能行的统一手感参数。 */
public final class InputTokens {
    private InputTokens() {}

    public static final float CURSOR_ACCELERATION = 1.5f;
    public static final int CURSOR_ACCELERATION_THRESHOLD = 6;
    public static final int MAX_TAP_MILLISECONDS = 200;
    public static final int MAX_TAP_TRAVEL_DISTANCE = 10;
    /** 第一下抬起后，第二下需在此时间内按下才按双击处理；必须小于 Wine 默认双击时限。 */
    public static final int DOUBLE_TAP_MILLISECONDS = 400;
    /** 双击两下轻点的最大落点间距（虚拟像素）。 */
    public static final int DOUBLE_TAP_DISTANCE = 48;
    /** 第二下按住未移动时，距第一下按下超过该时长即按双击补发左键按下。 */
    public static final int DOUBLE_TAP_CLICK_DECISION_MILLIS = 300;
    /** Wine 默认双击时限（GetDoubleClickTime，单位毫秒）。 */
    public static final int WINE_DOUBLE_CLICK_MILLIS = 500;
    /** Wine 双击判定的水平容差（SM_CXDOUBLECLK/2，单位像素）。 */
    public static final int WINE_DOUBLE_CLICK_HALF_WIDTH = 2;
    /** 拖动起手逃离双击判定矩形的单边偏移（虚拟像素，横纵两个方向同时超出容差）。 */
    public static final int WINE_DOUBLE_CLICK_ESCAPE_OFFSET = 14;
    /** 轻点抬起后到释放左键的延迟，保证窗口收到完整的按下与抬起。 */
    public static final int LEFT_RELEASE_DELAY_MILLIS = 30;
    public static final int LONG_PRESS_MILLIS = 520;
    public static final int MAX_TWO_FINGERS_SCROLL_DISTANCE = 350;
    public static final float SCROLL_STEP = 100f;
    public static final float TWO_FINGER_SCROLL_RESOLUTION_REF = 1000f;
    /** 左右边缘留给系统返回手势的宽度（dp）。 */
    public static final int EDGE_GESTURE_DP = 16;
    public static final long HANDLE_IDLE_FADE_MILLIS = 3000L;
    public static final float HANDLE_IDLE_ALPHA = 0.4f;
    public static final long BAR_AUTO_COLLAPSE_MILLIS = 4000L;
    public static final long BAR_ANIMATION_MILLIS = 180L;
    public static final long HANDLE_LOCK_MILLIS = 1000L;
    public static final int BAR_HEIGHT_DP = 48;
    public static final int HANDLE_WIDTH_DP = 96;
    public static final int HANDLE_HEIGHT_DP = 20;
    public static final int BAR_CORNER_DP = 16;
    public static final int BAR_BUTTON_DP = 48;
    public static final int MAX_BAR_WIDTH_PERCENT = 80;
}