package com.winlator.display;

/** 触控板、外接鼠标与顶部功能行的统一手感参数。 */
public final class InputTokens {
    private InputTokens() {}

    public static final float CURSOR_ACCELERATION = 1.5f;
    public static final int CURSOR_ACCELERATION_THRESHOLD = 6;
    public static final int MAX_TAP_MILLISECONDS = 200;
    public static final int MAX_TAP_TRAVEL_DISTANCE = 10;
    public static final int DOUBLE_TAP_MILLISECONDS = 320;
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