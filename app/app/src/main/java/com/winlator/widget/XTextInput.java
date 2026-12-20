package com.winlator.widget;

import android.content.Context;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.InputMethodManager;

import com.winlator.xserver.XServer;

/** 供交互视图接入系统输入法的公共方法。 */
public final class XTextInput {
    private XTextInput() {}

    public static void configureEditorInfo(EditorInfo outAttrs) {
        if (outAttrs == null) return;
        outAttrs.inputType = android.text.InputType.TYPE_CLASS_TEXT
                | android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE;
        outAttrs.imeOptions = EditorInfo.IME_ACTION_NONE
                | EditorInfo.IME_FLAG_NO_EXTRACT_UI
                | EditorInfo.IME_FLAG_NO_FULLSCREEN;
        outAttrs.initialSelStart = 0;
        outAttrs.initialSelEnd = 0;
    }

    public static InputConnection createConnection(View view, XServer xServer) {
        if (view == null || xServer == null) return null;
        return new XServerInputConnection(view, xServer, xServer.getTextInjector());
    }

    /** 仅用于需要在已有输入连接视图上立即显示软键盘的简单场景；会话内统一走 ImeController。 */
    public static boolean showSoftKeyboard(View view) {
        if (view == null) return false;
        Context context = view.getContext();
        if (!(context instanceof android.app.Activity)) return false;
        android.app.Activity activity = (android.app.Activity)context;
        if (activity.isFinishing()) return false;
        view.setFocusable(true);
        view.setFocusableInTouchMode(true);
        if (!view.requestFocus()) return false;
        InputMethodManager imm = (InputMethodManager)context.getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm == null) return false;
        return imm.showSoftInput(view, InputMethodManager.SHOW_IMPLICIT);
    }
}
