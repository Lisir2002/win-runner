package com.winlator.widget;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.StateListDrawable;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.widget.FrameLayout;

import com.winlator.display.InputTokens;
import com.winlator.renderer.GLRenderer;
import com.winlator.renderer.ViewTransformation;
import com.winlator.winhandler.MouseEventFlags;
import com.winlator.winhandler.WinHandler;
import com.winlator.xserver.Pointer;
import com.winlator.xserver.XServer;

/**
 * 相对触控板与外接鼠标输入：单指滑动移动指针、轻点左键、长按右键、双指滚动与右键、
 * 四指轻点回调；坐标统一使用 GLRenderer 的 ViewTransformation 映射到虚拟桌面。
 */
public class TouchpadView extends View implements View.OnCapturedPointerListener {
    private static final byte MAX_FINGERS = 4;
    public static final float CURSOR_ACCELERATION = InputTokens.CURSOR_ACCELERATION;
    public static final int CURSOR_ACCELERATION_THRESHOLD = InputTokens.CURSOR_ACCELERATION_THRESHOLD;
    public static final int MAX_TAP_MILLISECONDS = InputTokens.MAX_TAP_MILLISECONDS;
    public static final int MAX_TAP_TRAVEL_DISTANCE = InputTokens.MAX_TAP_TRAVEL_DISTANCE;

    /** 单指轻点与双击回调，供输入法时机控制使用。 */
    public interface TapListener {
        void onSingleTap(int virtualX, int virtualY);
        void onDoubleTap(int virtualX, int virtualY);
    }

    private TapListener tapListener;
    private int contentBottomInset = 0;
    private boolean longPressRightClickEnabled = true;
    private int longPressPointerId = -1;
    private Finger longPressFinger = null;
    private Runnable longPressRunnable = null;
    private final Finger[] fingers = new Finger[MAX_FINGERS];
    private byte numFingers = 0;
    private float sensitivity = 1.0f;
    private Finger mouseMoveFinger = null;
    private boolean pointerButtonLeftEnabled = true;
    private boolean pointerButtonRightEnabled = true;
    private boolean moveCursorToTouchpoint = false;
    private Finger fingerPointerButtonLeft;
    private Finger fingerPointerButtonRight;
    private float scrollAccumY = 0;
    private float scrollAccumX = 0;
    private float mouseScrollAccumY = 0;
    private float mouseScrollAccumX = 0;
    private boolean scrolling = false;
    private final XServer xServer;
    private Runnable fourFingersTapCallback;
    private long lastTapTime = 0;
    private int lastTapX = 0;
    private int lastTapY = 0;
    private final float density;
    private final int edgeGestureGuard;

    public TouchpadView(Context context, XServer xServer, boolean capturePointerOnExternalMouse) {
        super(context);
        this.xServer = xServer;
        density = context.getResources().getDisplayMetrics().density;
        edgeGestureGuard = Math.round(density * InputTokens.EDGE_GESTURE_DP);
        setLayoutParams(new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        setBackground(createTransparentBackground());
        setClickable(true);
        setFocusable(true);
        setFocusableInTouchMode(true);

        if (capturePointerOnExternalMouse) {
            setOnCapturedPointerListener(this);
            setOnClickListener(view -> {
                if (requestFocus()) requestPointerCapture();
            });
        }
    }

    private static StateListDrawable createTransparentBackground() {
        StateListDrawable stateListDrawable = new StateListDrawable();
        ColorDrawable focusedDrawable = new ColorDrawable(Color.TRANSPARENT);
        ColorDrawable defaultDrawable = new ColorDrawable(Color.TRANSPARENT);

        stateListDrawable.addState(new int[]{android.R.attr.state_focused}, focusedDrawable);
        stateListDrawable.addState(new int[0], defaultDrawable);
        return stateListDrawable;
    }

    private float[] toVirtual(float viewX, float viewY) {
        GLRenderer renderer = xServer.getRenderer();
        if (renderer != null) {
            ViewTransformation transformation = renderer.getViewTransformation();
            return new float[]{transformation.toVirtualX(viewX), transformation.toVirtualY(viewY)};
        }
        return new float[]{viewX, viewY};
    }

    private class Finger {
        private int x;
        private int y;
        private final int startX;
        private final int startY;
        private int lastX;
        private int lastY;
        private final long touchTime;

        public Finger(float viewX, float viewY) {
            float[] transformedPoint = toVirtual(viewX, viewY);
            this.x = this.startX = this.lastX = Math.round(transformedPoint[0]);
            this.y = this.startY = this.lastY = Math.round(transformedPoint[1]);
            touchTime = System.currentTimeMillis();
        }

        public void update(float viewX, float viewY) {
            lastX = this.x;
            lastY = this.y;
            float[] transformedPoint = toVirtual(viewX, viewY);
            this.x = Math.round(transformedPoint[0]);
            this.y = Math.round(transformedPoint[1]);
        }

        private int deltaX() {
            float dx = (x - lastX) * sensitivity;
            if (Math.abs(dx) > InputTokens.CURSOR_ACCELERATION_THRESHOLD) {
                dx *= InputTokens.CURSOR_ACCELERATION;
            }
            return Math.round(dx);
        }

        private int deltaY() {
            float dy = (y - lastY) * sensitivity;
            if (Math.abs(dy) > InputTokens.CURSOR_ACCELERATION_THRESHOLD) {
                dy *= InputTokens.CURSOR_ACCELERATION;
            }
            return Math.round(dy);
        }

        private boolean isTap() {
            return (System.currentTimeMillis() - touchTime) < InputTokens.MAX_TAP_MILLISECONDS
                    && travelDistance() < InputTokens.MAX_TAP_TRAVEL_DISTANCE;
        }

        private float travelDistance() {
            return (float)Math.hypot(x - startX, y - startY);
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        int actionIndex = event.getActionIndex();
        int pointerId = event.getPointerId(actionIndex);
        int actionMasked = event.getActionMasked();
        if (pointerId >= MAX_FINGERS) return true;

        if (actionMasked == MotionEvent.ACTION_DOWN && !event.isFromSource(InputDevice.SOURCE_MOUSE)) {
            float x = event.getX();
            // 左右边缘留给系统返回手势，触控板不抢事件。
            if (x < edgeGestureGuard || x > getWidth() - edgeGestureGuard) return false;
        }

        switch (actionMasked) {
            case MotionEvent.ACTION_DOWN:
            case MotionEvent.ACTION_POINTER_DOWN:
                if (event.isFromSource(InputDevice.SOURCE_MOUSE)) return true;
                scrollAccumY = 0;
                scrollAccumX = 0;
                scrolling = false;
                Finger newFinger = new Finger(event.getX(actionIndex), event.getY(actionIndex));
                fingers[pointerId] = newFinger;
                numFingers++;

                if (numFingers == 1 && isEnabled() && longPressRightClickEnabled) {
                    scheduleLongPress(pointerId, newFinger);
                }
                else if (numFingers > 1) {
                    cancelLongPressTimer();
                }
                break;
            case MotionEvent.ACTION_MOVE:
                if (event.isFromSource(InputDevice.SOURCE_MOUSE)) {
                    float[] transformedPoint = toVirtual(event.getX(), event.getY());
                    if (isEnabled()) xServer.injectPointerMove(Math.round(transformedPoint[0]), Math.round(transformedPoint[1]));
                }
                else {
                    for (byte i = 0; i < MAX_FINGERS; i++) {
                        if (fingers[i] != null) {
                            int pointerIndex = event.findPointerIndex(i);
                            if (pointerIndex >= 0) {
                                fingers[i].update(event.getX(pointerIndex), event.getY(pointerIndex));
                                if (longPressFinger == fingers[i] && fingers[i].travelDistance() > InputTokens.MAX_TAP_TRAVEL_DISTANCE) cancelLongPressTimer();
                                handleFingerMove(fingers[i]);
                            }
                            else {
                                handleFingerUp(fingers[i]);
                                fingers[i] = null;
                                numFingers--;
                            }
                        }
                    }
                }
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_POINTER_UP:
                if (fingers[pointerId] != null) {
                    fingers[pointerId].update(event.getX(actionIndex), event.getY(actionIndex));
                    handleFingerUp(fingers[pointerId]);
                    if (longPressFinger == fingers[pointerId]) cancelLongPressTimer();
                    fingers[pointerId] = null;
                    numFingers--;
                }
                break;
            case MotionEvent.ACTION_CANCEL:
                cancelLongPressTimer();
                for (byte i = 0; i < MAX_FINGERS; i++) fingers[i] = null;
                numFingers = 0;
                break;
        }

        return true;
    }

    private void scheduleLongPress(final int pointerId, final Finger finger) {
        cancelLongPressTimer();
        longPressPointerId = pointerId;
        longPressFinger = finger;
        longPressRunnable = () -> {
            if (longPressFinger != finger || numFingers != 1 || !isEnabled()) return;
            if (finger.travelDistance() > InputTokens.MAX_TAP_TRAVEL_DISTANCE) return;
            longPressFinger = null;
            longPressPointerId = -1;
            longPressRunnable = null;
            if (moveCursorToTouchpoint) xServer.injectPointerMove(finger.x, finger.y);
            xServer.injectPointerButtonPress(Pointer.Button.BUTTON_RIGHT);
            xServer.injectPointerButtonRelease(Pointer.Button.BUTTON_RIGHT);
        };
        postDelayed(longPressRunnable, InputTokens.LONG_PRESS_MILLIS);
    }

    private void cancelLongPressTimer() {
        if (longPressRunnable != null) {
            removeCallbacks(longPressRunnable);
            longPressRunnable = null;
        }
        longPressFinger = null;
        longPressPointerId = -1;
    }

    public void setTapListener(TapListener tapListener) {
        this.tapListener = tapListener;
    }

    public void setContentBottomInset(int insetPx) {
        contentBottomInset = Math.max(0, insetPx);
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

    public void setLongPressRightClickEnabled(boolean enabled) {
        this.longPressRightClickEnabled = enabled;
        if (!enabled) cancelLongPressTimer();
    }

    private void handleFingerUp(Finger finger1) {
        switch (numFingers) {
            case 1:
                if (finger1.isTap()) {
                    if (moveCursorToTouchpoint) xServer.injectPointerMove(finger1.x, finger1.y);
                    pressPointerButtonLeft(finger1);
                    long now = System.currentTimeMillis();
                    boolean doubleTap = (now - lastTapTime) <= InputTokens.DOUBLE_TAP_MILLISECONDS
                            && Math.hypot(finger1.x - lastTapX, finger1.y - lastTapY) < 48;
                    if (doubleTap) {
                        lastTapTime = 0;
                        if (tapListener != null) tapListener.onDoubleTap(finger1.x, finger1.y);
                    }
                    else {
                        lastTapTime = now;
                        lastTapX = finger1.x;
                        lastTapY = finger1.y;
                        if (tapListener != null) tapListener.onSingleTap(finger1.x, finger1.y);
                    }
                }
                break;
            case 2:
                Finger finger2 = findSecondFinger(finger1);
                if (finger2 != null && finger1.isTap()) {
                    if (moveCursorToTouchpoint) xServer.injectPointerMove(finger1.x, finger1.y);
                    pressPointerButtonRight(finger1);
                }
                break;
            case 4:
                if (fourFingersTapCallback != null) {
                    for (byte i = 0; i < 4; i++) {
                        if (fingers[i] != null && !fingers[i].isTap()) return;
                    }
                    fourFingersTapCallback.run();
                }
                break;
        }

        releasePointerButtonLeft(finger1);
        releasePointerButtonRight(finger1);
    }

    private void handleFingerMove(Finger finger1) {
        if (!isEnabled()) return;
        boolean skipPointerMove = false;

        Finger finger2 = numFingers == 2 ? findSecondFinger(finger1) : null;
        if (finger2 != null) {
            final float resolutionScale = InputTokens.TWO_FINGER_SCROLL_RESOLUTION_REF / Math.min(xServer.screenInfo.width, xServer.screenInfo.height);
            float currDistance = (float)Math.hypot(finger1.x - finger2.x, finger1.y - finger2.y) * resolutionScale;

            if (currDistance < InputTokens.MAX_TWO_FINGERS_SCROLL_DISTANCE) {
                float dx = ((finger1.x + finger2.x) * 0.5f) - ((finger1.lastX + finger2.lastX) * 0.5f);
                float dy = ((finger1.y + finger2.y) * 0.5f) - ((finger1.lastY + finger2.lastY) * 0.5f);
                scrollAccumY += dy;
                scrollAccumX += dx;

                if (Math.abs(scrollAccumY) >= Math.abs(scrollAccumX)) {
                    if (scrollAccumY < -InputTokens.SCROLL_STEP) {
                        xServer.injectPointerButtonPress(Pointer.Button.BUTTON_SCROLL_DOWN);
                        xServer.injectPointerButtonRelease(Pointer.Button.BUTTON_SCROLL_DOWN);
                        scrollAccumY = 0;
                    }
                    else if (scrollAccumY > InputTokens.SCROLL_STEP) {
                        xServer.injectPointerButtonPress(Pointer.Button.BUTTON_SCROLL_UP);
                        xServer.injectPointerButtonRelease(Pointer.Button.BUTTON_SCROLL_UP);
                        scrollAccumY = 0;
                    }
                }
                else {
                    if (scrollAccumX < -InputTokens.SCROLL_STEP) {
                        xServer.injectPointerButtonPress(Pointer.Button.BUTTON_SCROLL_CLICK_LEFT);
                        xServer.injectPointerButtonRelease(Pointer.Button.BUTTON_SCROLL_CLICK_LEFT);
                        scrollAccumX = 0;
                    }
                    else if (scrollAccumX > InputTokens.SCROLL_STEP) {
                        xServer.injectPointerButtonPress(Pointer.Button.BUTTON_SCROLL_CLICK_RIGHT);
                        xServer.injectPointerButtonRelease(Pointer.Button.BUTTON_SCROLL_CLICK_RIGHT);
                        scrollAccumX = 0;
                    }
                }
                scrolling = true;
            }
            else if (currDistance >= InputTokens.MAX_TWO_FINGERS_SCROLL_DISTANCE && !xServer.pointer.isButtonPressed(Pointer.Button.BUTTON_LEFT) &&
                     finger2.travelDistance() < InputTokens.MAX_TAP_TRAVEL_DISTANCE) {
                pressPointerButtonLeft(finger1);
                skipPointerMove = true;
            }
        }

        if (!scrolling && numFingers <= 2 && !skipPointerMove) {
            if (moveCursorToTouchpoint && numFingers == 1) {
                xServer.injectPointerMove(finger1.x, finger1.y);
            }
            else {
                int dx = finger1.deltaX();
                int dy = finger1.deltaY();

                WinHandler winHandler = xServer.getWinHandler();
                if (xServer.isRelativeMouseMovement()) {
                    winHandler.mouseEvent(MouseEventFlags.MOVE, dx, dy, 0);
                }
                else xServer.injectPointerMoveDelta(dx, dy);
            }
        }
    }

    public void mouseMove(float x, float y, int action) {
        switch (action) {
            case MotionEvent.ACTION_DOWN:
                mouseMoveFinger = new Finger(x, y);
                break;
            case MotionEvent.ACTION_MOVE:
                if (mouseMoveFinger != null) {
                    mouseMoveFinger.update(x, y);
                    handleFingerMove(mouseMoveFinger);
                }
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                mouseMoveFinger = null;
                break;
        }
    }

    private Finger findSecondFinger(Finger finger) {
        for (byte i = 0; i < MAX_FINGERS; i++) {
            if (fingers[i] != null && fingers[i] != finger) return fingers[i];
        }
        return null;
    }

    private void pressPointerButtonLeft(Finger finger) {
        if (isEnabled() && pointerButtonLeftEnabled && !xServer.pointer.isButtonPressed(Pointer.Button.BUTTON_LEFT)) {
            xServer.injectPointerButtonPress(Pointer.Button.BUTTON_LEFT);
            fingerPointerButtonLeft = finger;
        }
    }

    private void pressPointerButtonRight(Finger finger) {
        if (isEnabled() && pointerButtonRightEnabled && !xServer.pointer.isButtonPressed(Pointer.Button.BUTTON_RIGHT)) {
            xServer.injectPointerButtonPress(Pointer.Button.BUTTON_RIGHT);
            fingerPointerButtonRight = finger;
        }
    }

    private void releasePointerButtonLeft(final Finger finger) {
        if (isEnabled() && pointerButtonLeftEnabled && finger == fingerPointerButtonLeft && xServer.pointer.isButtonPressed(Pointer.Button.BUTTON_LEFT)) {
            postDelayed(() -> {
                xServer.injectPointerButtonRelease(Pointer.Button.BUTTON_LEFT);
                fingerPointerButtonLeft = null;
            }, 30);
        }
    }

    private void releasePointerButtonRight(final Finger finger) {
        if (isEnabled() && pointerButtonRightEnabled && finger == fingerPointerButtonRight && xServer.pointer.isButtonPressed(Pointer.Button.BUTTON_RIGHT)) {
            postDelayed(() -> {
                xServer.injectPointerButtonRelease(Pointer.Button.BUTTON_RIGHT);
                fingerPointerButtonRight = null;
            }, 30);
        }
    }

    public void setSensitivity(float sensitivity) {
        this.sensitivity = sensitivity;
    }

    public boolean isPointerButtonLeftEnabled() {
        return pointerButtonLeftEnabled;
    }

    public void setPointerButtonLeftEnabled(boolean pointerButtonLeftEnabled) {
        this.pointerButtonLeftEnabled = pointerButtonLeftEnabled;
    }

    public boolean isPointerButtonRightEnabled() {
        return pointerButtonRightEnabled;
    }

    public void setPointerButtonRightEnabled(boolean pointerButtonRightEnabled) {
        this.pointerButtonRightEnabled = pointerButtonRightEnabled;
    }

    public void setFourFingersTapCallback(Runnable fourFingersTapCallback) {
        this.fourFingersTapCallback = fourFingersTapCallback;
    }

    public boolean isMoveCursorToTouchpoint() {
        return moveCursorToTouchpoint;
    }

    public void setMoveCursorToTouchpoint(boolean moveCursorToTouchpoint) {
        this.moveCursorToTouchpoint = moveCursorToTouchpoint;
    }

    private static Pointer.Button buttonForActionButton(int actionButton) {
        switch (actionButton) {
            case MotionEvent.BUTTON_PRIMARY:
                return Pointer.Button.BUTTON_LEFT;
            case MotionEvent.BUTTON_SECONDARY:
                return Pointer.Button.BUTTON_RIGHT;
            case MotionEvent.BUTTON_TERTIARY:
                return Pointer.Button.BUTTON_MIDDLE;
            case MotionEvent.BUTTON_BACK:
                return Pointer.Button.BUTTON_BACK;
            case MotionEvent.BUTTON_FORWARD:
                return Pointer.Button.BUTTON_FORWARD;
            default:
                return null;
        }
    }

    private void emitScrollClick(Pointer.Button button) {
        xServer.injectPointerButtonPress(button);
        xServer.injectPointerButtonRelease(button);
    }

    public boolean onExternalMouseEvent(MotionEvent event) {
        boolean handled = false;
        if (isEnabled() && event.isFromSource(InputDevice.SOURCE_MOUSE)) {
            switch (event.getAction()) {
                case MotionEvent.ACTION_BUTTON_PRESS:
                case MotionEvent.ACTION_BUTTON_RELEASE: {
                    Pointer.Button button = buttonForActionButton(event.getActionButton());
                    if (button != null) {
                        if (event.getAction() == MotionEvent.ACTION_BUTTON_PRESS) xServer.injectPointerButtonPress(button);
                        else xServer.injectPointerButtonRelease(button);
                    }
                    handled = true;
                    break;
                }
                case MotionEvent.ACTION_HOVER_MOVE:
                case MotionEvent.ACTION_MOVE: {
                    float[] transformedPoint = toVirtual(event.getX(), event.getY());
                    xServer.injectPointerMove(Math.round(transformedPoint[0]), Math.round(transformedPoint[1]));
                    handled = true;
                    break;
                }
                case MotionEvent.ACTION_SCROLL: {
                    mouseScrollAccumY += event.getAxisValue(MotionEvent.AXIS_VSCROLL);
                    mouseScrollAccumX += event.getAxisValue(MotionEvent.AXIS_HSCROLL);
                    while (mouseScrollAccumY >= 1.0f) {
                        emitScrollClick(Pointer.Button.BUTTON_SCROLL_UP);
                        mouseScrollAccumY -= 1.0f;
                    }
                    while (mouseScrollAccumY <= -1.0f) {
                        emitScrollClick(Pointer.Button.BUTTON_SCROLL_DOWN);
                        mouseScrollAccumY += 1.0f;
                    }
                    while (mouseScrollAccumX >= 1.0f) {
                        emitScrollClick(Pointer.Button.BUTTON_SCROLL_CLICK_RIGHT);
                        mouseScrollAccumX -= 1.0f;
                    }
                    while (mouseScrollAccumX <= -1.0f) {
                        emitScrollClick(Pointer.Button.BUTTON_SCROLL_CLICK_LEFT);
                        mouseScrollAccumX += 1.0f;
                    }
                    handled = true;
                    break;
                }
            }
        }
        return handled;
    }

    public float[] computeDeltaPoint(float lastX, float lastY, float x, float y) {
        final float[] result = {0, 0};
        float[] previous = toVirtual(lastX, lastY);
        float[] current = toVirtual(x, y);
        result[0] = current[0] - previous[0];
        result[1] = current[1] - previous[1];
        return result;
    }

    @Override
    public boolean onCapturedPointer(View view, MotionEvent event) {
        if (event.getAction() == MotionEvent.ACTION_MOVE) {
            float dx = event.getX() * sensitivity;
            if (Math.abs(dx) > InputTokens.CURSOR_ACCELERATION_THRESHOLD) dx *= InputTokens.CURSOR_ACCELERATION;

            float dy = event.getY() * sensitivity;
            if (Math.abs(dy) > InputTokens.CURSOR_ACCELERATION_THRESHOLD) dy *= InputTokens.CURSOR_ACCELERATION;

            xServer.injectPointerMoveDelta(Math.round(dx), Math.round(dy));
            return true;
        }
        else {
            event.setSource(event.getSource() | InputDevice.SOURCE_MOUSE);
            return onExternalMouseEvent(event);
        }
    }
}