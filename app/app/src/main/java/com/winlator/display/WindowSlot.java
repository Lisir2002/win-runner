package com.winlator.display;

import android.graphics.Rect;
import android.graphics.RectF;

/**
 * 任务在屏幕上的落位：屏幕区域（像素）+ 对应的虚拟桌面区域（XServer 坐标）。
 * 两者通过线性缩放相互换算，供渲染与触摸输入共用同一份几何信息。
 */
public class WindowSlot {
    public final RectF screenRect;
    public final Rect virtualRect;
    public final float scaleX;
    public final float scaleY;

    public WindowSlot(RectF screenRect, Rect virtualRect) {
        this.screenRect = new RectF(screenRect);
        this.virtualRect = new Rect(virtualRect);
        this.scaleX = virtualRect.width() > 0 ? screenRect.width() / virtualRect.width() : 1.0f;
        this.scaleY = virtualRect.height() > 0 ? screenRect.height() / virtualRect.height() : 1.0f;
    }

    public boolean contains(float screenX, float screenY) {
        return screenRect.contains(screenX, screenY);
    }

    public float[] screenToVirtual(float screenX, float screenY) {
        float vx = virtualRect.left + (screenX - screenRect.left) / Math.max(scaleX, 0.0001f);
        float vy = virtualRect.top + (screenY - screenRect.top) / Math.max(scaleY, 0.0001f);
        return new float[]{vx, vy};
    }

    public float[] virtualToScreen(float virtualX, float virtualY) {
        float sx = screenRect.left + (virtualX - virtualRect.left) * scaleX;
        float sy = screenRect.top + (virtualY - virtualRect.top) * scaleY;
        return new float[]{sx, sy};
    }

    /** 在可用屏幕区域中按比例居中适配一个虚拟桌面矩形。 */
    public static WindowSlot fit(RectF bounds, Rect virtualRect) {
        int vw = Math.max(1, virtualRect.width());
        int vh = Math.max(1, virtualRect.height());
        float scale = Math.min(bounds.width() / vw, bounds.height() / vh);
        float w = vw * scale;
        float h = vh * scale;
        float left = bounds.left + (bounds.width() - w) * 0.5f;
        float top = bounds.top + (bounds.height() - h) * 0.5f;
        return new WindowSlot(new RectF(left, top, left + w, top + h), virtualRect);
    }

    /** 把虚拟矩形按工作区宽高分别拉伸铺满，用于单窗口/最大化填满工作区。 */
    public static WindowSlot fill(RectF bounds, Rect virtualRect) {
        return new WindowSlot(new RectF(bounds), virtualRect);
    }

    public WindowSlot translated(float dx, float dy, RectF bounds) {
        RectF moved = new RectF(screenRect);
        moved.offset(dx, dy);
        if (bounds != null) {
            if (moved.left < bounds.left) moved.offsetTo(bounds.left, moved.top);
            if (moved.top < bounds.top) moved.offsetTo(moved.left, bounds.top);
            if (moved.right > bounds.right) moved.offset(moved.right - bounds.right, 0);
            if (moved.bottom > bounds.bottom) moved.offset(0, moved.bottom - bounds.bottom);
            if (moved.left < bounds.left) moved.offsetTo(bounds.left, moved.top);
            if (moved.top < bounds.top) moved.offsetTo(moved.left, bounds.top);
        }
        return new WindowSlot(moved, virtualRect);
    }
}