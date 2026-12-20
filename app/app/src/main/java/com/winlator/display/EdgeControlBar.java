package com.winlator.display;

import android.animation.ValueAnimator;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.ShapeDrawable;
import android.graphics.drawable.shapes.RoundRectShape;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.winlator.R;

import java.util.Arrays;

/**
 * 顶部吸附功能行：默认只露出一条小把手，点击或下拉展开功能条。
 * 作为浮层覆盖在 Wine 桌面之上，不占用工作区、不参与渲染，只拦截自身矩形内的触摸。
 */
public class EdgeControlBar extends ViewGroup {
    public interface Listener {
        void onKeyboardClicked();
        void onTouchpadClicked();
        void onDisplayClicked();
        void onMoreClicked();
        void onExitClicked();
        void onExpandedChanged(boolean expanded);
        void onLockChanged(boolean locked);
    }

    private static final int COLOR_BAR_BG = 0xCC1B222B;
    private static final int COLOR_HANDLE_BG = 0x991B222B;
    private static final int COLOR_ICON = 0xFFFFFFFF;
    private static final int COLOR_ICON_ACCENT = 0xFF4C8DFF;
    private static final int COLOR_ICON_DANGER = 0xFFE5484D;

    private final float density;
    private final Listener listener;
    private final HandleView handleView;
    private final LinearLayout barView;
    private LinearImageView keyboardButton;
    private LinearImageView touchpadButton;
    private int workAreaLeft = 0;
    private int workAreaTop = 0;
    private int workAreaWidth = 0;
    private int workAreaHeight = 0;
    private final int handleWidth;
    private final int handleHeight;
    private final int barHeight;
    private boolean expanded = false;
    private boolean locked = false;
    private float expandProgress = 0f;
    private ValueAnimator animator;
    private boolean longPressConsumed = false;
    private boolean handlePressed = false;
    private float handleDownRawY = 0f;
    private final Runnable longPressRunnable;
    private final Runnable idleFadeRunnable;
    private final Runnable autoCollapseRunnable;

    public EdgeControlBar(Context context, Listener listener) {
        super(context);
        this.listener = listener;
        density = context.getResources().getDisplayMetrics().density;
        longPressRunnable = () -> {
            longPressConsumed = true;
            setLocked(!locked);
            listener.onLockChanged(locked);
        };
        autoCollapseRunnable = this::collapse;
        handleWidth = Math.round(InputTokens.HANDLE_WIDTH_DP * density);
        handleHeight = Math.round(InputTokens.HANDLE_HEIGHT_DP * density);
        barHeight = Math.round(InputTokens.BAR_HEIGHT_DP * density);
        setClipChildren(false);
        setClickable(false);

        handleView = new HandleView(context);
        idleFadeRunnable = () -> handleView.animate().alpha(InputTokens.HANDLE_IDLE_ALPHA).setDuration(200).start();
        addView(handleView);

        barView = new LinearLayout(context);
        barView.setOrientation(LinearLayout.HORIZONTAL);
        barView.setGravity(Gravity.CENTER_VERTICAL);
        int pad = Math.round(4 * density);
        barView.setPadding(pad, 0, pad, 0);
        GradientDrawable background = new GradientDrawable();
        float radius = InputTokens.BAR_CORNER_DP * density;
        background.setCornerRadii(new float[]{0, 0, 0, 0, radius, radius, radius, radius});
        background.setColor(COLOR_BAR_BG);
        barView.setBackground(background);
        barView.setClickable(true);
        addView(barView);

        keyboardButton = addButton(R.drawable.icon_keyboard, context.getString(R.string.keyboard), COLOR_ICON, () -> listener.onKeyboardClicked());
        touchpadButton = addButton(R.drawable.icon_input_controls, context.getString(R.string.control_touchpad), COLOR_ICON, () -> listener.onTouchpadClicked());
        addButton(R.drawable.icon_display_settings, context.getString(R.string.control_display), COLOR_ICON, () -> listener.onDisplayClicked());
        addButton(R.drawable.icon_menu, context.getString(R.string.control_more), COLOR_ICON, () -> listener.onMoreClicked());
        addButton(R.drawable.icon_exit, context.getString(R.string.exit), COLOR_ICON_DANGER, () -> listener.onExitClicked());
        barView.setVisibility(View.GONE);
        scheduleIdleFade();
    }

    private LinearImageView addButton(int iconRes, String label, int tintColor, Runnable onClick) {
        LinearImageView button = new LinearImageView(getContext(), iconRes, label, tintColor);
        button.setOnClickListener(v -> {
            resetIdleFade();
            // 点击后重置自动收起计时，具体行为由宿主决定。
            scheduleAutoCollapse();
            onClick.run();
        });
        barView.addView(button, new LinearLayout.LayoutParams(Math.round(InputTokens.BAR_BUTTON_DP * density), Math.round(InputTokens.BAR_BUTTON_DP * density)));
        return button;
    }

    private int dp(float value) {
        return Math.round(value * density);
    }

    public void setWorkArea(int left, int top, int width, int height) {
        if (left == workAreaLeft && top == workAreaTop && width == workAreaWidth && height == workAreaHeight) return;
        workAreaLeft = left;
        workAreaTop = top;
        workAreaWidth = width;
        workAreaHeight = height;
        requestLayout();
    }

    public boolean isExpanded() {
        return expanded;
    }

    public boolean isLocked() {
        return locked;
    }

    public void setLocked(boolean locked) {
        if (this.locked == locked) {
            if (locked && expanded) collapse();
            updateHandleAlpha();
            invalidate();
            return;
        }
        this.locked = locked;
        if (locked && expanded) collapse();
        if (!locked) scheduleIdleFade();
        updateHandleAlpha();
        handleView.invalidate();
    }

    private void updateHandleAlpha() {
        handleView.animate().cancel();
        handleView.setAlpha(locked ? 0.25f : 1.0f);
    }

    public void setKeyboardActive(boolean active) {
        keyboardButton.setTintColor(active ? COLOR_ICON_ACCENT : COLOR_ICON);
    }

    public void setTouchpadDirectMode(boolean directMode) {
        touchpadButton.setTintColor(directMode ? COLOR_ICON_ACCENT : COLOR_ICON);
    }

    public void expand() {
        if (expanded || locked) return;
        expanded = true;
        listener.onExpandedChanged(true);
        animateProgress(1f);
        scheduleAutoCollapse();
        resetIdleFade();
    }

    public void collapse() {
        if (!expanded && expandProgress == 0f) return;
        boolean wasExpanded = expanded;
        expanded = false;
        removeCallbacks(autoCollapseRunnable);
        animateProgress(0f);
        resetIdleFade();
        if (wasExpanded) listener.onExpandedChanged(false);
    }

    public void toggleExpanded() {
        if (expanded) collapse();
        else expand();
    }

    private void animateProgress(float target) {
        if (animator != null) animator.cancel();
        animator = ValueAnimator.ofFloat(expandProgress, target);
        animator.setDuration(InputTokens.BAR_ANIMATION_MILLIS);
        animator.setInterpolator(new DecelerateInterpolator());
        animator.addUpdateListener(animation -> {
            expandProgress = (float)animation.getAnimatedValue();
            updateChildrenVisibility();
            requestLayout();
        });
        animator.start();
    }

    private void updateChildrenVisibility() {
        barView.setVisibility(expandProgress > 0.001f ? View.VISIBLE : View.GONE);
        barView.setAlpha(expandProgress);
    }

    private void scheduleIdleFade() {
        removeCallbacks(idleFadeRunnable);
        if (locked) return;
        handleView.animate().cancel();
        handleView.setAlpha(1f);
        postDelayed(idleFadeRunnable, InputTokens.HANDLE_IDLE_FADE_MILLIS);
    }

    private void resetIdleFade() {
        if (!locked) scheduleIdleFade();
    }

    private void scheduleAutoCollapse() {
        if (!expanded) return;
        removeCallbacks(autoCollapseRunnable);
        postDelayed(autoCollapseRunnable, InputTokens.BAR_AUTO_COLLAPSE_MILLIS);
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int width = MeasureSpec.getSize(widthMeasureSpec);
        int height = MeasureSpec.getSize(heightMeasureSpec);
        setMeasuredDimension(width, height);
        handleView.measure(MeasureSpec.makeMeasureSpec(handleWidth, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(handleHeight, MeasureSpec.EXACTLY));
        int maxBarWidth = Math.round(width * InputTokens.MAX_BAR_WIDTH_PERCENT / 100f);
        barView.measure(MeasureSpec.makeMeasureSpec(maxBarWidth, MeasureSpec.AT_MOST),
                MeasureSpec.makeMeasureSpec(barHeight, MeasureSpec.EXACTLY));
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        int areaLeft = workAreaWidth > 0 ? workAreaLeft : 0;
        int areaWidth = workAreaWidth > 0 ? workAreaWidth : getWidth();
        int areaTop = workAreaTop;
        int centerX = areaLeft + areaWidth / 2;

        int barWidth = barView.getMeasuredWidth();
        int barLeft = centerX - barWidth / 2;
        barLeft = Math.max(areaLeft, Math.min(barLeft, areaLeft + areaWidth - barWidth));
        int barTop = areaTop + Math.round((expandProgress - 1f) * barHeight);
        barView.layout(barLeft, barTop, barLeft + barWidth, barTop + barHeight);

        int handleTop = areaTop + Math.round(expandProgress * barHeight);
        int handleLeft = centerX - handleWidth / 2;
        handleView.layout(handleLeft, handleTop, handleLeft + handleWidth, handleTop + handleHeight);
        handleView.setExpandedLook(expanded);
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        if (ev.getActionMasked() == MotionEvent.ACTION_DOWN && expanded && isInsideBar(ev.getRawX(), ev.getRawY())) {
            scheduleAutoCollapse();
        }
        return super.dispatchTouchEvent(ev);
    }

    /** 判断屏幕坐标点是否落在展开后的功能条或把手矩形内。 */
    public boolean isInsideBar(float screenX, float screenY) {
        if (!expanded) return false;
        return isPointInsideView(barView, screenX, screenY) || isPointInsideView(handleView, screenX, screenY);
    }

    private static boolean isPointInsideView(View view, float screenX, float screenY) {
        int[] location = new int[2];
        view.getLocationOnScreen(location);
        return screenX >= location[0] && screenX <= location[0] + view.getWidth()
                && screenY >= location[1] && screenY <= location[1] + view.getHeight();
    }

    private class HandleView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path arrowPath = new Path();
        private boolean expandedLook = false;

        HandleView(Context context) {
            super(context);
            setClickable(true);
            setContentDescription(context.getString(R.string.control_bar_handle));
            paint.setColor(COLOR_HANDLE_BG);
            setOnTouchListener((v, event) -> onHandleTouch(event));
        }

        void setExpandedLook(boolean expandedLook) {
            this.expandedLook = expandedLook;
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float w = getWidth();
            float h = getHeight();
            if (locked && !expandedLook) {
                paint.setStyle(Paint.Style.FILL);
                float lineH = Math.max(1f, density);
                canvas.drawRoundRect(w * 0.25f, 0, w * 0.75f, lineH, lineH, lineH, paint);
                return;
            }
            paint.setStyle(Paint.Style.FILL);
            float pillH = 5f * density;
            canvas.drawRoundRect(0, 0, w, pillH, pillH * 0.5f, pillH * 0.5f, paint);

            // 下方小箭头：收起时向下提示下拉，展开时向上提示收起。
            float cx = w * 0.5f;
            float arrowTop = pillH + 4f * density;
            float arrowW = 5f * density;
            float arrowH = 4f * density;
            arrowPath.reset();
            if (expandedLook) {
                arrowPath.moveTo(cx - arrowW, arrowTop + arrowH);
                arrowPath.lineTo(cx, arrowTop);
                arrowPath.lineTo(cx + arrowW, arrowTop + arrowH);
            }
            else {
                arrowPath.moveTo(cx - arrowW, arrowTop);
                arrowPath.lineTo(cx, arrowTop + arrowH);
                arrowPath.lineTo(cx + arrowW, arrowTop);
            }
            arrowPath.close();
            canvas.drawPath(arrowPath, paint);
        }

        private boolean onHandleTouch(MotionEvent event) {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    handlePressed = true;
                    longPressConsumed = false;
                    handleDownRawY = event.getRawY();
                    resetIdleFade();
                    removeCallbacks(longPressRunnable);
                    postDelayed(longPressRunnable, InputTokens.HANDLE_LOCK_MILLIS);
                    return true;
                case MotionEvent.ACTION_MOVE:
                    if (!handlePressed) return true;
                    float dy = event.getRawY() - handleDownRawY;
                    float threshold = 12f * density;
                    if (Math.abs(dy) > threshold) {
                        removeCallbacks(longPressRunnable);
                    }
                    if (dy > threshold && !longPressConsumed) {
                        if (!locked) expand();
                        handlePressed = false;
                    }
                    else if (dy < -threshold && !longPressConsumed) {
                        collapse();
                        handlePressed = false;
                    }
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    removeCallbacks(longPressRunnable);
                    boolean click = event.getActionMasked() == MotionEvent.ACTION_UP && handlePressed && !longPressConsumed;
                    handlePressed = false;
                    if (click && !locked) toggleExpanded();
                    resetIdleFade();
                    return true;
            }
            return true;
        }
    }

    /** 功能条按钮：图标 + 可选的 9sp 小字标签，支持激活色与危险色。 */
    private class LinearImageView extends LinearLayout {
        private final ImageView imageView;
        private final TextView textView;

        LinearImageView(Context context, int iconRes, String label, int tintColor) {
            super(context);
            setOrientation(HORIZONTAL);
            setGravity(Gravity.CENTER);
            setClickable(true);
            setFocusable(true);
            setContentDescription(label);
            float radius = 12f * density;
            ShapeDrawable mask = new ShapeDrawable(new RoundRectShape(new float[]{radius, radius, radius, radius, radius, radius, radius, radius}, null, null));
            setBackground(new android.graphics.drawable.RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT), mask));

            imageView = new ImageView(context);
            imageView.setImageResource(iconRes);
            imageView.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
            imageView.setImageTintList(ColorStateList.valueOf(tintColor));
            addView(imageView, new LinearLayout.LayoutParams(dp(22), dp(22)));
            textView = null;
        }

        void setTintColor(int color) {
            imageView.setImageTintList(ColorStateList.valueOf(color));
        }
    }
}