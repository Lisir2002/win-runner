package com.winlator.display;

import android.graphics.Bitmap;

import java.util.Locale;

/**
 * 应用目录项。presentation 字段用于标记系统应用的呈现方式：NATIVE 表示优先用原生页面渲染，
 * 原生页面未实现时自动回退到 Wine 窗口。
 */
public class AppDescriptor {
    public enum Kind { SYSTEM, EXTERNAL, DYNAMIC, NATIVE_ONLY }

    public enum Presentation { WINE_WINDOW, NATIVE }

    public final String appId;
    public final String name;
    public final Kind kind;
    public final Presentation presentation;
    public final int iconResId;
    public final String executable;
    public final String arguments;
    public final String wmClass;
    public final String nativePageId;
    public final String sourcePath;

    public String iconPath = "";
    public int iconIndex = -1;
    public Bitmap resolvedIcon;
    public boolean iconLoading;
    public boolean builtin;
    public boolean internal;

    public AppDescriptor(String appId, String name, Kind kind, Presentation presentation, int iconResId,
                         String executable, String arguments, String wmClass, String nativePageId, String sourcePath) {
        this.appId = appId;
        this.name = name;
        this.kind = kind;
        this.presentation = presentation;
        this.iconResId = iconResId;
        this.executable = executable != null ? executable : "";
        this.arguments = arguments != null ? arguments : "";
        this.wmClass = wmClass != null ? wmClass : "";
        this.nativePageId = nativePageId;
        this.sourcePath = sourcePath != null ? sourcePath : "";
    }

    public boolean isSystem() {
        return kind == Kind.SYSTEM || kind == Kind.NATIVE_ONLY;
    }

    public boolean isBuiltin() {
        return builtin || appId != null && appId.startsWith("builtin:");
    }

    public boolean isInternal() {
        return internal;
    }

    public boolean isNativePageAvailable() {
        return presentation == Presentation.NATIVE && nativePageId != null && NativeAppRegistry.isAvailable(nativePageId);
    }

    /** 实际生效的呈现方式：原生页面不可用时回退为 Wine 窗口。 */
    public Presentation effectivePresentation() {
        return isNativePageAvailable() ? Presentation.NATIVE : Presentation.WINE_WINDOW;
    }

    public boolean usesNativePage() {
        return effectivePresentation() == Presentation.NATIVE;
    }

    public boolean hasExecutable() {
        return executable != null && !executable.isEmpty();
    }

    /** 是否参与 Wine 窗口按类名/可执行文件名的匹配（原生系统应用优先走自己的页面）。 */
    public boolean usableInWine() {
        return presentation == Presentation.WINE_WINDOW && hasExecutable();
    }

    public String getExecutableName() {
        if (executable.isEmpty()) return "";
        String normalized = executable.replace('/', '\\');
        int index = normalized.lastIndexOf('\\');
        String name = index >= 0 ? normalized.substring(index + 1) : normalized;
        return name.toLowerCase(Locale.ROOT);
    }

    public boolean matchesClassName(String className) {
        if (className == null || className.isEmpty()) return false;
        String lower = className.toLowerCase(Locale.ROOT);
        if (!wmClass.isEmpty() && wmClass.equalsIgnoreCase(className)) return true;
        String exeName = getExecutableName();
        if (exeName.isEmpty()) return false;
        if (exeName.equals(lower)) return true;
        String stripped = exeName.endsWith(".exe") ? exeName.substring(0, exeName.length() - 4) : exeName;
        return !stripped.isEmpty() && stripped.equals(lower);
    }
}
