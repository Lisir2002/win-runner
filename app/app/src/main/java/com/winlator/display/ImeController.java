package com.winlator.display;

import android.app.Activity;
import android.content.Context;
import android.content.res.Configuration;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.ResultReceiver;
import android.view.View;
import android.view.inputmethod.InputMethodManager;

import com.winlator.core.LogManager;

import java.util.ArrayList;
import java.util.List;

/**
 * 软键盘四态状态机：HIDDEN → REQUESTED → SHOWN → HIDING。
 * 所有显示与隐藏都只通过 show()/hide() 进入，顶部功能行按钮与窗口手势只观察状态。
 * 显示采用一次请求 + ResultReceiver 确认，失败只重试一次，不使用 SHOW_FORCED。
 */
public class ImeController {
    public enum State { HIDDEN, REQUESTED, SHOWN, HIDING }

    public interface TargetProvider {
        View getTarget();
    }

    public interface Listener {
        void onStateChanged(State state);
    }

    private static final long RESULT_TIMEOUT_MILLIS = 600L;
    private static final long RETRY_DELAY_MILLIS = 150L;
    private static final long HIDING_SETTLE_MILLIS = 450L;

    private final Activity activity;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final TargetProvider targetProvider;
    private final List<Listener> listeners = new ArrayList<>();
    private State state = State.HIDDEN;
    private int retryCount = 0;
    private int requestToken = 0;
    private boolean imeVisibleByInsets = false;
    private Runnable pendingTimeout;
    private final Runnable hidingSettleRunnable = () -> {
        if (state == State.HIDING) setState(State.HIDDEN);
    };

    public ImeController(Activity activity, TargetProvider targetProvider) {
        this.activity = activity;
        this.targetProvider = targetProvider;
    }

    public State getState() {
        return state;
    }

    public boolean isActive() {
        return state == State.SHOWN || state == State.REQUESTED;
    }

    public void addListener(Listener listener) {
        if (listener != null && !listeners.contains(listener)) listeners.add(listener);
    }

    public void removeListener(Listener listener) {
        listeners.remove(listener);
    }

    private void setState(State newState) {
        if (state == newState) return;
        LogManager.i("ime", state.name() + " -> " + newState.name());
        state = newState;
        List<Listener> snapshot = new ArrayList<>(listeners);
        for (Listener listener : snapshot) listener.onStateChanged(newState);
    }

    public boolean hasPhysicalKeyboard() {
        Configuration configuration = activity.getResources().getConfiguration();
        return configuration.keyboard != Configuration.KEYBOARD_NOKEYS;
    }

    public void toggle() {
        if (isActive()) hide();
        else show();
    }

    public void show() {
        if (isActive() || hasPhysicalKeyboard()) return;
        View target = targetProvider.getTarget();
        if (target == null) return;
        retryCount = 0;
        final int token = ++requestToken;
        target.setFocusable(true);
        target.setFocusableInTouchMode(true);
        if (!target.isFocused()) target.requestFocus();
        setState(State.REQUESTED);
        scheduleShow(target, token, 0);
    }

    private void scheduleShow(final View target, final int token, long delay) {
        handler.postDelayed(() -> {
            if (token != requestToken || state != State.REQUESTED) return;
            InputMethodManager imm = getInputMethodManager();
            if (imm == null) {
                fail(token);
                return;
            }
            if (!target.isAttachedToWindow() || target.getWindowToken() == null) {
                retryOrFail(target, token);
                return;
            }
            boolean shown = imm.showSoftInput(target, InputMethodManager.SHOW_IMPLICIT, new ResultReceiver(handler) {
                @Override
                protected void onReceiveResult(int resultCode, Bundle resultData) {
                    if (token != requestToken || state != State.REQUESTED) return;
                    if (resultCode == InputMethodManager.RESULT_SHOWN || resultCode == InputMethodManager.RESULT_UNCHANGED_SHOWN) {
                        markShown();
                    }
                    else retryOrFail(target, token);
                }
            });
            if (!shown) retryOrFail(target, token);
            else scheduleTimeout(token);
        }, delay);
    }

    private void scheduleTimeout(final int token) {
        clearTimeout();
        pendingTimeout = () -> {
            if (token != requestToken || state != State.REQUESTED) return;
            View target = targetProvider.getTarget();
            InputMethodManager imm = getInputMethodManager();
            if (target != null && imm != null && imm.isActive(target)) markShown();
            else retryOrFail(target, token);
        };
        handler.postDelayed(pendingTimeout, RESULT_TIMEOUT_MILLIS);
    }

    private void retryOrFail(final View target, final int token) {
        if (token != requestToken || state != State.REQUESTED) return;
        if (retryCount < 1 && target != null) {
            retryCount++;
            scheduleShow(target, token, RETRY_DELAY_MILLIS);
        }
        else fail(token);
    }

    private void markShown() {
        clearTimeout();
        if (state == State.REQUESTED || state == State.HIDING) setState(State.SHOWN);
    }

    private void fail(int token) {
        if (token != requestToken) return;
        clearTimeout();
        if (state == State.REQUESTED || state == State.HIDING) setState(State.HIDDEN);
    }

    public void hide() {
        if (state == State.HIDDEN || state == State.HIDING) return;
        requestToken++;
        clearTimeout();
        View target = targetProvider.getTarget();
        InputMethodManager imm = getInputMethodManager();
        if (target != null && imm != null) {
            IBinder windowToken = target.getWindowToken();
            if (windowToken != null) imm.hideSoftInputFromWindow(windowToken, 0);
        }
        if (state == State.REQUESTED && !imeVisibleByInsets) {
            setState(State.HIDDEN);
            return;
        }
        setState(State.HIDING);
        handler.removeCallbacks(hidingSettleRunnable);
        handler.postDelayed(hidingSettleRunnable, HIDING_SETTLE_MILLIS);
    }

    /** 系统输入法可见性回调（WindowInsets.Type.ime()）。 */
    public void onImeVisibilityChanged(boolean visible) {
        imeVisibleByInsets = visible;
        if (visible) {
            clearTimeout();
            handler.removeCallbacks(hidingSettleRunnable);
            if (state != State.SHOWN) setState(State.SHOWN);
        }
        else if (state == State.SHOWN || state == State.HIDING) {
            clearTimeout();
            handler.removeCallbacks(hidingSettleRunnable);
            setState(State.HIDDEN);
        }
    }

    /** Activity 失焦、进后台或锁屏时收起键盘。 */
    public void handlePauseOrFocusLost() {
        if (state == State.REQUESTED || state == State.SHOWN) hide();
    }

    private InputMethodManager getInputMethodManager() {
        return (InputMethodManager)activity.getSystemService(Context.INPUT_METHOD_SERVICE);
    }

    private void clearTimeout() {
        if (pendingTimeout != null) {
            handler.removeCallbacks(pendingTimeout);
            pendingTimeout = null;
        }
    }
}