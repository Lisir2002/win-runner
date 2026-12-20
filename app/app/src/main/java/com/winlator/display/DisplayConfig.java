package com.winlator.display;

import com.winlator.xserver.ScreenInfo;

/**
 * 显示配置派生规则：由当前窗口工作区（整屏可用区减去系统栏与刘海安全区）
 * 推导虚拟桌面分辨率与 DPI 缩放档。
 * 纯计算逻辑，便于单元测试覆盖。
 */
public final class DisplayConfig {
    public static final String TIER_POWER_SAVER = "1280";
    public static final String TIER_BALANCED = "1920";
    public static final String TIER_HIGH = "2560";
    public static final String TIER_NATIVE = "native";
    public static final String DEFAULT_TIER = TIER_BALANCED;
    /** 顺序与界面档位列表一致：省电、均衡、高清、原生。 */
    public static final String[] TIERS = {TIER_POWER_SAVER, TIER_BALANCED, TIER_HIGH, TIER_NATIVE};

    public static final int BASE_DPI = 96;
    public static final float BASE_WIDTH_DP = 720f;

    private DisplayConfig() {}

    /** 把容器里保存的档位值或旧版分辨率值统一成档位标识。 */
    public static String normalizeTier(String value) {
        if (value == null) return DEFAULT_TIER;
        String trimmed = value.trim().toLowerCase(java.util.Locale.ROOT);
        if (trimmed.equals(TIER_POWER_SAVER) || trimmed.equals(TIER_BALANCED)
                || trimmed.equals(TIER_HIGH) || trimmed.equals(TIER_NATIVE)) {
            return trimmed;
        }
        if (trimmed.endsWith("x")) trimmed = trimmed.substring(0, trimmed.length() - 1);
        if (trimmed.matches("\\d{3,4}x\\d{3,4}")) {
            // 旧版默认值 1280x720 统一迁移到新的均衡档位。
            if (trimmed.equals("1280x720")) return DEFAULT_TIER;
            try {
                String[] parts = trimmed.split("x");
                int longEdge = Math.max(Integer.parseInt(parts[0]), Integer.parseInt(parts[1]));
                if (longEdge <= 1366) return TIER_POWER_SAVER;
                if (longEdge <= 1920) return TIER_BALANCED;
                if (longEdge <= 2560) return TIER_HIGH;
                return TIER_NATIVE;
            }
            catch (NumberFormatException ignored) {
                return DEFAULT_TIER;
            }
        }
        return DEFAULT_TIER;
    }

    public static int indexOfTier(String tier) {
        String normalized = normalizeTier(tier);
        for (int i = 0; i < TIERS.length; i++) {
            if (TIERS[i].equals(normalized)) return i;
        }
        return 1;
    }

    public static String tierAt(int index) {
        if (index < 0 || index >= TIERS.length) return DEFAULT_TIER;
        return TIERS[index];
    }

    public static int tierLongEdge(String tier) {
        String normalized = normalizeTier(tier);
        if (normalized.equals(TIER_NATIVE)) return Integer.MAX_VALUE;
        return Integer.parseInt(normalized);
    }

    /**
     * 按工作区比例派生虚拟分辨率：
     * 比例严格取工作区比例，长边按档位封顶，宽高取偶数并做下限保护。
     */
    public static ScreenInfo deriveScreenInfo(int workWidth, int workHeight, String tier) {
        int safeWidth = Math.max(1, workWidth);
        int safeHeight = Math.max(1, workHeight);
        boolean landscape = safeWidth >= safeHeight;
        int longEdge = Math.max(safeWidth, safeHeight);
        int shortEdge = Math.min(safeWidth, safeHeight);

        int cap = tierLongEdge(tier);
        int targetLong = Math.min(longEdge, cap);
        double ratio = (double)shortEdge / (double)longEdge;
        int targetShort = (int)Math.round(targetLong * ratio);

        int minShort = 160;
        int minLong = ScreenInfo.MIN_WIDTH;
        if (targetShort < minShort) {
            targetShort = minShort;
            targetLong = (int)Math.round(targetShort / ratio);
        }
        if (targetLong < minLong) targetLong = minLong;

        int evenLong = toEven(targetLong);
        int evenShort = toEven(targetShort);
        if (evenShort < 2) evenShort = 2;

        int width = landscape ? evenLong : evenShort;
        int height = landscape ? evenShort : evenLong;
        return new ScreenInfo(width, height);
    }

    /** 由工作区像素与屏幕密度推导 DPI（96 对应 100% 缩放）。 */
    public static int deriveDpi(int workWidthPx, int workHeightPx, float density) {
        if (density <= 0f) density = 1f;
        float longEdgeDp = Math.max(workWidthPx, workHeightPx) / density;
        float rawScale = longEdgeDp / BASE_WIDTH_DP;
        float scale;
        if (rawScale < 1.125f) scale = 1.0f;
        else if (rawScale < 1.375f) scale = 1.25f;
        else scale = 1.5f;
        return Math.round(BASE_DPI * scale);
    }

    /** 手动覆盖值有效时优先使用，否则使用派生值。 */
    public static int resolveDpi(int derivedDpi, String overrideValue) {
        if (overrideValue != null && overrideValue.trim().matches("\\d{2,3}")) {
            try {
                int value = Integer.parseInt(overrideValue.trim());
                if (value >= 48 && value <= 480) return value;
            }
            catch (NumberFormatException ignored) {}
        }
        return derivedDpi;
    }

    public static int scalePercent(int dpi) {
        return Math.round(dpi * 100f / BASE_DPI);
    }

    private static int toEven(int value) {
        int even = value - (value & 1);
        return Math.max(2, even);
    }
}