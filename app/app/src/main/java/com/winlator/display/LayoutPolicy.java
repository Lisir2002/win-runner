package com.winlator.display;

import android.graphics.RectF;

import com.winlator.xserver.XServer;

/**
 * 任务窗口布局策略。当前提供单窗口全屏策略，后续分屏、悬浮窗、最近任务等只需替换实现，
 * 渲染与输入路由均只依赖本接口产出的 WindowSlot。
 */
public interface LayoutPolicy {
    String getId();

    WindowSlot layout(AppTask task, RectF availableBounds, int desktopWidth, int desktopHeight, XServer xServer);

    boolean supportsFloatingDrag();

    default WindowSlot moveFloatingSlot(AppTask task, WindowSlot current, float dx, float dy, RectF availableBounds) {
        return current;
    }
}