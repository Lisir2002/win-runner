package com.winlator.display;

/**
 * 容器的显示模式。两套模式共用同一套底层会话（Wine 进程、XServer 窗口树、应用目录、任务模型与输入事件源），
 * 只切换上层的展示与渲染方式，切换时不会重启 Wine 会话。
 */
public enum DisplayMode {
    DESKTOP("desktop"),
    MOBILE("mobile");

    public final String id;

    DisplayMode(String id) {
        this.id = id;
    }

    public static DisplayMode parse(String value) {
        if (value != null) {
            for (DisplayMode mode : values()) {
                if (mode.id.equalsIgnoreCase(value)) return mode;
            }
        }
        return DESKTOP;
    }
}