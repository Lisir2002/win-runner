package com.winlator.display;

import android.graphics.Rect;
import android.graphics.RectF;

import com.winlator.xserver.XServer;

/** 当前使用的单窗口全屏策略：把任务窗口的虚拟桌面区域等比铺满可用屏幕区域。 */
public class SingleWindowFullscreenPolicy implements LayoutPolicy {
    @Override
    public String getId() {
        return "single-fullscreen";
    }

    @Override
    public WindowSlot layout(AppTask task, RectF availableBounds, int desktopWidth, int desktopHeight, XServer xServer) {
        Rect virtualRect = task != null ? task.computeVirtualBounds(xServer) : null;
        if (virtualRect == null || virtualRect.width() <= 1 || virtualRect.height() <= 1) {
            virtualRect = new Rect(0, 0, Math.max(1, desktopWidth), Math.max(1, desktopHeight));
        }
        return WindowSlot.fill(availableBounds, virtualRect);
    }

    @Override
    public boolean supportsFloatingDrag() {
        return false;
    }
}