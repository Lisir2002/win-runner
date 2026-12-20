package com.winlator.display;

import android.view.View;

/**
 * 任务呈现宿主：Wine 窗口任务通过窗口槽位渲染，原生页面任务直接承载 Android 视图。
 * 两种宿主共用同一套任务模型与顶部操作条，后续多窗口布局只需调整传入的 WindowSlot。
 */
public interface TaskHost {
    int TOP_BAR_DP = 42;

    View getView();

    void updateSlot(AppTask task, WindowSlot slot);

    void show();

    void hide();

    void capturePreview();

    void release();
}