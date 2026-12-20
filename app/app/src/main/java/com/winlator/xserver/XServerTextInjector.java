package com.winlator.xserver;

import android.os.Handler;
import android.os.Looper;

import java.util.ArrayDeque;

/**
 * 把输入法提交的文本按顺序注入 XServer。
 * 多个字符会分帧发送，让客户端在下一个字符映射变更前先处理当前的 MappingNotify 与按键事件，
 * 从而保证 Unicode keysym 注入在 Wine 中稳定转换为字符。
 */
public class XServerTextInjector {
    private static final long CHAR_INTERVAL_MS = 22;
    private static final long KEY_INTERVAL_MS = 12;

    private static final class Op {
        final int codePoint;
        final XKeycode key;

        Op(int codePoint) {
            this.codePoint = codePoint;
            this.key = null;
        }

        Op(XKeycode key) {
            this.codePoint = 0;
            this.key = key;
        }

        boolean isKey() {
            return key != null;
        }
    }

    private final XServer xServer;
    private final Handler handler;
    private final ArrayDeque<Op> queue = new ArrayDeque<>();
    private boolean scheduled = false;
    private boolean suspended = false;

    private final Runnable stepRunnable = new Runnable() {
        @Override
        public void run() {
            scheduled = false;
            Op op = queue.poll();
            if (op == null) return;
            inject(op);
            if (!queue.isEmpty()) scheduleNext(op.isKey() ? KEY_INTERVAL_MS : CHAR_INTERVAL_MS);
        }
    };

    public XServerTextInjector(XServer xServer) {
        this.xServer = xServer;
        this.handler = new Handler(Looper.getMainLooper());
    }

    /** 壳内输入控件聚焦时挂起 Wine 文本注入，避免按键落到后台窗口。 */
    public void setSuspended(boolean suspended) {
        this.suspended = suspended;
        if (suspended) clear();
    }

    public boolean isSuspended() {
        return suspended;
    }

    public void typeText(CharSequence text) {
        if (suspended || text == null || text.length() == 0) return;
        int i = 0;
        while (i < text.length()) {
            int cp = Character.codePointAt(text, i);
            i += Character.charCount(cp);
            if (cp == '\n' || cp == '\r') {
                queue.add(new Op(XKeycode.KEY_ENTER));
            }
            else if (cp == '\t') {
                queue.add(new Op(XKeycode.KEY_TAB));
            }
            else if (cp == '\b') {
                queue.add(new Op(XKeycode.KEY_BKSP));
            }
            else if (TextInputMapping.keysymForCodePoint(cp) != 0) {
                queue.add(new Op(cp));
            }
        }
        scheduleNext(0);
    }

    public void backspace(int count) {
        if (suspended) return;
        for (int i = 0; i < count; i++) queue.add(new Op(XKeycode.KEY_BKSP));
        if (count > 0) scheduleNext(0);
    }

    public void delete(int count) {
        if (suspended) return;
        for (int i = 0; i < count; i++) queue.add(new Op(XKeycode.KEY_DEL));
        if (count > 0) scheduleNext(0);
    }

    public void pressKey(XKeycode key) {
        if (suspended || key == null) return;
        queue.add(new Op(key));
        scheduleNext(0);
    }

    public void clear() {
        queue.clear();
        handler.removeCallbacks(stepRunnable);
        scheduled = false;
    }

    private void scheduleNext(long delay) {
        if (scheduled || queue.isEmpty()) return;
        scheduled = true;
        if (delay <= 0) handler.post(stepRunnable);
        else handler.postDelayed(stepRunnable, delay);
    }

    private void inject(Op op) {
        if (op.isKey()) {
            xServer.injectKeyPress(op.key, 0);
            xServer.injectKeyRelease(op.key);
            return;
        }

        int cp = op.codePoint;
        if (TextInputMapping.isPrintableAscii(cp)) {
            boolean[] shift = new boolean[1];
            XKeycode key = findAsciiKeycode(cp, shift);
            if (key != null) {
                if (shift[0]) xServer.injectKeyPress(XKeycode.KEY_SHIFT_L);
                xServer.injectKeyPress(key, cp);
                xServer.injectKeyRelease(key);
                if (shift[0]) xServer.injectKeyRelease(XKeycode.KEY_SHIFT_L);
                return;
            }
        }

        int keysym = TextInputMapping.keysymForCodePoint(cp);
        if (keysym == 0) return;
        XKeycode customKey = xServer.keyboard.nextCustomKeycode();
        xServer.injectKeyPress(customKey, keysym);
        xServer.injectKeyRelease(customKey);
    }

    private XKeycode findAsciiKeycode(int codePoint, boolean[] shiftOut) {
        Keyboard keyboard = xServer.keyboard;
        for (XKeycode key : XKeycode.values()) {
            if (key == XKeycode.KEY_NONE || key == XKeycode.KEY_MAX || key.isCustomKey()) continue;
            int index = (key.id - Keyboard.MIN_KEYCODE) * Keyboard.KEYSYMS_PER_KEYCODE;
            if (index < 0 || index + 1 >= keyboard.keysyms.length) continue;
            int minKeysym = keyboard.keysyms[index];
            int maxKeysym = keyboard.keysyms[index + 1];
            if (minKeysym == codePoint) {
                shiftOut[0] = false;
                return key;
            }
            if (minKeysym != codePoint && maxKeysym == codePoint) {
                shiftOut[0] = true;
                return key;
            }
        }
        return null;
    }
}
