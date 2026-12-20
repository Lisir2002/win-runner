package com.winlator.xserver;

/**
 * 文本输入到 X11 keysym 的映射规则。
 * ASCII 可打印字符使用现有键位表，Latin-1 直接使用对应 keysym，
 * 其余 BMP 字符使用 X11 Unicode keysym（0x01000000 + 码点），
 * Wine x11drv 会将该范围 keysym 直接转换为 Unicode 字符并投递 WM_CHAR。
 */
public final class TextInputMapping {
    public static final int UNICODE_KEYSYM_OFFSET = 0x01000000;
    public static final int UNICODE_KEYSYM_MIN = 0x01000100;
    public static final int UNICODE_KEYSYM_MAX = 0x0100FFFF;

    private TextInputMapping() {}

    public static boolean isPrintableAscii(int codePoint) {
        return codePoint >= 0x20 && codePoint <= 0x7E;
    }

    public static boolean isLatin1(int codePoint) {
        return codePoint >= 0x20 && codePoint <= 0xFF && codePoint != 0x7F;
    }

    public static boolean isBmp(int codePoint) {
        return codePoint >= 0 && codePoint <= 0xFFFF;
    }

    /** 返回码点对应的 X11 keysym；换行、制表、退格等控制字符返回 0，由调用方按功能键注入。 */
    public static int keysymForCodePoint(int codePoint) {
        if (codePoint < 0x20 || codePoint == 0x7F || codePoint > 0xFFFF) return 0;
        if (codePoint < 0x100) return codePoint;
        return UNICODE_KEYSYM_OFFSET | codePoint;
    }

    public static boolean isUnicodeDirectKeysym(int keysym) {
        return keysym >= UNICODE_KEYSYM_MIN && keysym <= UNICODE_KEYSYM_MAX;
    }
}
