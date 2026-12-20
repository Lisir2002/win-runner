package com.winlator.display;

import android.graphics.Color;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

/** Wine 窗口任务宿主：窗口内容由 GLRenderer 按槽位聚焦渲染，这里提供触摸输入路由与顶部操作条。 */
public class WineTaskHost extends TaskHostChrome implements TaskHost {
    private final InputRouter inputRouter;

    public WineTaskHost(DisplayController controller, AppTask task) {
        super(controller, task);
        content.setBackgroundColor(Color.TRANSPARENT);
        inputRouter = new InputRouter(controller.getActivity(), controller.getXServer());
        content.addView(inputRouter, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        inputRouter.setSession(task, null, controller.getLayoutPolicy(), controller.getContentBounds(),
                (t, dx, dy) -> controller.onFloatingDrag(t, dx, dy));
        inputRouter.setTapListener(() -> controller.onMobileWineTap(task));
    }

    @Override
    public View getView() {
        return root;
    }

    public View getInputView() {
        return inputRouter;
    }

    @Override
    public void updateSlot(AppTask task, WindowSlot slot) {
        updateTitle();
        inputRouter.updateSession(task, slot, controller.getContentBounds());
    }

    @Override
    public void show() {
        inputRouter.cancelGesture();
    }

    @Override
    public void hide() {
        inputRouter.cancelGesture();
    }

    @Override
    public void capturePreview() {
        controller.requestTaskPreview(task);
    }

    @Override
    public void release() {
        inputRouter.cancelGesture();
    }
}