package com.winlator.display;

import android.content.Context;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;

import com.winlator.core.UnitUtils;
import com.winlator.math.Mathf;
import com.winlator.xserver.Pointer;
import com.winlator.widget.XTextInput;
import com.winlator.xserver.XServer;

/**
 * 输入路由：把触摸事件按 WindowSlot 的屏幕矩形映射到虚拟桌面坐标并分发给 XServer，
 * 同时提供长按右键、双指滚动以及悬浮窗拖动（由 LayoutPolicy 声明是否支持）。
 */
public class InputRouter extends View {
    public interface Listener {
        void onFloatingDrag(AppTask task, float dx, float dy);
    }

    private static final int MAX_POINTERS = 4;
    private static final long LONG_PRESS_MS = 520;
    private static final float TAP_SLOP_DP = 8;

    private final XServer xServer;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private AppTask task;
    private WindowSlot slot;
    private LayoutPolicy layoutPolicy;
    private RectF availableBounds;
    private Listener listener;

    private final int[] pointerIds = new int[MAX_POINTERS];
    private final float[] pointerX = new float[MAX_POINTERS];
    private final float[] pointerY = new float[MAX_POINTERS];
    private int pointerCount = 0;

    private boolean leftDown = false;
    private boolean longPressTriggered = false;
    private boolean scrollMode = false;
    private boolean floatingDrag = false;
    private float scrollAccumY = 0;
    private float lastScrollAvgY = 0;
    private float downX = 0;
    private float downY = 0;
    private float lastDragX = 0;
    private float lastDragY = 0;
    private Runnable longPressRunnable;
    private Runnable tapListener;
    private long downTime = 0;

    public InputRouter(Context context, XServer xServer) {
        super(context);
        this.xServer = xServer;
        setBackgroundColor(0x00000000);
        setClickable(true);
        setFocusable(true);
        setFocusableInTouchMode(true);
    }

    public void setTapListener(Runnable tapListener) {
        this.tapListener = tapListener;
    }

    @Override
    public boolean onCheckIsTextEditor() {
        return true;
    }

    @Override
    public InputConnection onCreateInputConnection(EditorInfo outAttrs) {
        XTextInput.configureEditorInfo(outAttrs);
        return XTextInput.createConnection(this, xServer);
    }

    public void setSession(AppTask task, WindowSlot slot, LayoutPolicy layoutPolicy, RectF availableBounds, Listener listener) {
        this.task = task;
        this.slot = slot;
        this.layoutPolicy = layoutPolicy;
        this.availableBounds = availableBounds;
        this.listener = listener;
        cancelLongPressTimer();
        releaseButtons();
    }

    public void updateSession(AppTask task, WindowSlot slot, RectF availableBounds) {
        this.task = task;
        this.slot = slot;
        this.availableBounds = availableBounds;
    }

    private int findIndex(int pointerId) {
        for (int i = 0; i < pointerCount; i++) {
            if (pointerIds[i] == pointerId) return i;
        }
        return -1;
    }

    private void removePointer(int pointerId) {
        int index = findIndex(pointerId);
        if (index < 0) return;
        for (int i = index; i < pointerCount - 1; i++) {
            pointerIds[i] = pointerIds[i + 1];
            pointerX[i] = pointerX[i + 1];
            pointerY[i] = pointerY[i + 1];
        }
        pointerCount--;
    }

    private void addPointer(int pointerId, float x, float y) {
        if (pointerCount >= MAX_POINTERS || findIndex(pointerId) >= 0) return;
        pointerIds[pointerCount] = pointerId;
        pointerX[pointerCount] = x;
        pointerY[pointerCount] = y;
        pointerCount++;
    }

    private float averageY() {
        if (pointerCount == 0) return 0;
        float sum = 0;
        for (int i = 0; i < pointerCount; i++) sum += pointerY[i];
        return sum / pointerCount;
    }

    private float[] toVirtual(float x, float y) {
        if (slot == null) return new float[]{x, y};
        float[] mapped = slot.screenToVirtual(x, y);
        Rect virtualRect = slot.virtualRect;
        mapped[0] = Mathf.clamp((int)mapped[0], virtualRect.left, Math.max(virtualRect.left, virtualRect.right - 1));
        mapped[1] = Mathf.clamp((int)mapped[1], virtualRect.top, Math.max(virtualRect.top, virtualRect.bottom - 1));
        return mapped;
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (slot == null) return true;
        int action = event.getActionMasked();
        int actionIndex = event.getActionIndex();
        int pointerId = event.getPointerId(actionIndex);

        switch (action) {
            case MotionEvent.ACTION_DOWN: {
                pointerCount = 0;
                addPointer(pointerId, event.getX(actionIndex), event.getY(actionIndex));
                resetGesture();
                downX = pointerX[0];
                downY = pointerY[0];
                lastDragX = downX;
                lastDragY = downY;
                downTime = SystemClock.uptimeMillis();

                if (layoutPolicy != null && layoutPolicy.supportsFloatingDrag() && slot.contains(downX, downY)) {
                    float handleHeight = UnitUtils.dpToPx(28);
                    if (downY <= slot.screenRect.top + handleHeight) {
                        floatingDrag = true;
                        return true;
                    }
                }

                if (slot.contains(downX, downY)) {
                    float[] vp = toVirtual(downX, downY);
                    xServer.injectPointerMove((int)vp[0], (int)vp[1]);
                    xServer.injectPointerButtonPress(Pointer.Button.BUTTON_LEFT);
                    leftDown = true;
                    scheduleLongPress();
                }
                return true;
            }
            case MotionEvent.ACTION_POINTER_DOWN: {
                addPointer(pointerId, event.getX(actionIndex), event.getY(actionIndex));
                cancelLongPressTimer();
                if (leftDown) {
                    xServer.injectPointerButtonRelease(Pointer.Button.BUTTON_LEFT);
                    leftDown = false;
                }
                if (pointerCount >= 2) {
                    scrollMode = true;
                    scrollAccumY = 0;
                    lastScrollAvgY = averageY();
                }
                return true;
            }
            case MotionEvent.ACTION_MOVE: {
                for (int i = 0; i < event.getPointerCount() && i < MAX_POINTERS; i++) {
                    int id = event.getPointerId(i);
                    int index = findIndex(id);
                    if (index >= 0) {
                        pointerX[index] = event.getX(i);
                        pointerY[index] = event.getY(i);
                    }
                }
                if (floatingDrag) {
                    float x = event.getX(actionIndex);
                    float y = event.getY(actionIndex);
                    float dx = x - lastDragX;
                    float dy = y - lastDragY;
                    lastDragX = x;
                    lastDragY = y;
                    if (listener != null) listener.onFloatingDrag(task, dx, dy);
                    return true;
                }
                if (scrollMode && pointerCount >= 2) {
                    float avgY = averageY();
                    scrollAccumY += avgY - lastScrollAvgY;
                    lastScrollAvgY = avgY;
                    float threshold = UnitUtils.dpToPx(14);
                    if (scrollAccumY < -threshold) {
                        xServer.injectPointerButtonPress(Pointer.Button.BUTTON_SCROLL_DOWN);
                        xServer.injectPointerButtonRelease(Pointer.Button.BUTTON_SCROLL_DOWN);
                        scrollAccumY = 0;
                    }
                    else if (scrollAccumY > threshold) {
                        xServer.injectPointerButtonPress(Pointer.Button.BUTTON_SCROLL_UP);
                        xServer.injectPointerButtonRelease(Pointer.Button.BUTTON_SCROLL_UP);
                        scrollAccumY = 0;
                    }
                    return true;
                }
                if (pointerCount == 1) {
                    float x = pointerX[0];
                    float y = pointerY[0];
                    float slop = UnitUtils.dpToPx(TAP_SLOP_DP);
                    if ((x - downX) * (x - downX) + (y - downY) * (y - downY) > slop * slop) cancelLongPressTimer();
                    if (leftDown && !longPressTriggered) {
                        float[] vp = toVirtual(x, y);
                        xServer.injectPointerMove((int)vp[0], (int)vp[1]);
                    }
                }
                return true;
            }
            case MotionEvent.ACTION_POINTER_UP:
            case MotionEvent.ACTION_UP: {
                boolean singleTap = false;
                if (action == MotionEvent.ACTION_UP) {
                    float upX = event.getX(actionIndex);
                    float upY = event.getY(actionIndex);
                    float slop = UnitUtils.dpToPx(TAP_SLOP_DP);
                    float dx = upX - downX;
                    float dy = upY - downY;
                    singleTap = pointerCount == 1 && !longPressTriggered && !scrollMode && !floatingDrag
                            && slot.contains(downX, downY)
                            && dx * dx + dy * dy <= slop * slop
                            && SystemClock.uptimeMillis() - downTime <= 350;
                    floatingDrag = false;
                }
                cancelLongPressTimer();
                removePointer(pointerId);
                if (pointerCount == 0) {
                    if (leftDown) {
                        xServer.injectPointerButtonRelease(Pointer.Button.BUTTON_LEFT);
                        leftDown = false;
                    }
                    scrollMode = false;
                }
                if (singleTap && tapListener != null) tapListener.run();
                return true;
            }
            case MotionEvent.ACTION_CANCEL: {
                cancelGesture();
                return true;
            }
        }
        return true;
    }

    private void scheduleLongPress() {
        cancelLongPressTimer();
        longPressRunnable = () -> {
            if (pointerCount != 1 || scrollMode || floatingDrag || longPressTriggered) return;
            float x = pointerX[0];
            float y = pointerY[0];
            if (!slot.contains(x, y)) return;
            float[] vp = toVirtual(x, y);
            if (leftDown) {
                xServer.injectPointerButtonRelease(Pointer.Button.BUTTON_LEFT);
                leftDown = false;
            }
            xServer.injectPointerMove((int)vp[0], (int)vp[1]);
            xServer.injectPointerButtonPress(Pointer.Button.BUTTON_RIGHT);
            xServer.injectPointerButtonRelease(Pointer.Button.BUTTON_RIGHT);
            longPressTriggered = true;
        };
        handler.postDelayed(longPressRunnable, LONG_PRESS_MS);
    }

    private void cancelLongPressTimer() {
        if (longPressRunnable != null) {
            handler.removeCallbacks(longPressRunnable);
            longPressRunnable = null;
        }
    }

    private void resetGesture() {
        longPressTriggered = false;
        scrollMode = false;
        floatingDrag = false;
        scrollAccumY = 0;
        lastScrollAvgY = 0;
    }

    private void releaseButtons() {
        if (xServer != null && xServer.pointer.isButtonPressed(Pointer.Button.BUTTON_LEFT)) {
            xServer.injectPointerButtonRelease(Pointer.Button.BUTTON_LEFT);
        }
        leftDown = false;
    }

    public void cancelGesture() {
        cancelLongPressTimer();
        pointerCount = 0;
        releaseButtons();
        resetGesture();
    }

    @Override
    protected void onDetachedFromWindow() {
        cancelGesture();
        super.onDetachedFromWindow();
    }
}