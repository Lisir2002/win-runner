package com.winlator.display;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import com.winlator.R;
import com.winlator.core.ImageUtils;

/** 原生页面任务宿主：直接把系统应用的原生页面放进内容区域，并负责截图保存预览快照。 */
public class NativeTaskHost extends TaskHostChrome implements TaskHost {
    private final String pageId;
    private View pageView;

    public NativeTaskHost(DisplayController controller, AppTask task) {
        super(controller, task);
        this.pageId = task.app.nativePageId;
        content.setBackgroundColor(Color.parseColor("#1b1e21"));
        pageView = NativeAppRegistry.createView(pageId, controller.getActivity(), controller.getContainer(), controller.getWinHandler());
        if (pageView == null) {
            android.widget.TextView fallback = new android.widget.TextView(controller.getActivity());
            fallback.setText(R.string.native_page_unavailable);
            fallback.setTextColor(Color.WHITE);
            fallback.setTextSize(16);
            fallback.setPadding(24, 24, 24, 24);
            pageView = fallback;
        }
        content.addView(pageView, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    @Override
    public View getView() {
        return root;
    }

    @Override
    public void updateSlot(AppTask task, WindowSlot slot) {
        updateTitle();
    }

    @Override
    public void show() {}

    @Override
    public void hide() {}

    @Override
    public void capturePreview() {
        if (pageView == null) return;
        int width = pageView.getWidth();
        int height = pageView.getHeight();
        if (width <= 0 || height <= 0) return;
        try {
            Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(bitmap);
            pageView.draw(canvas);
            int[] size = ImageUtils.getScaledSize(width, height, 0, 320);
            Bitmap scaled = Bitmap.createScaledBitmap(bitmap, size[0], size[1], true);
            controller.getTaskManager().setNativePreview(task, scaled);
        }
        catch (Exception ignored) {}
    }

    @Override
    public void release() {
        NativeAppRegistry.releaseView(pageId, pageView);
        pageView = null;
    }
}