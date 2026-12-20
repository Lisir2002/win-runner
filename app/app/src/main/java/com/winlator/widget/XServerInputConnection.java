package com.winlator.widget;

import android.graphics.RectF;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.BaseInputConnection;
import android.view.inputmethod.CompletionInfo;
import android.view.inputmethod.CorrectionInfo;
import android.view.inputmethod.CursorAnchorInfo;
import android.view.inputmethod.ExtractedText;
import android.view.inputmethod.ExtractedTextRequest;
import android.view.inputmethod.InputContentInfo;
import android.view.inputmethod.InputMethodManager;

import com.winlator.renderer.GLRenderer;
import com.winlator.renderer.ViewTransformation;
import com.winlator.xserver.Pointer;
import com.winlator.xserver.XServer;
import com.winlator.xserver.XServerTextInjector;

/**
 * 面向 XServer 文本通道的 InputConnection。
 * 输入法组字与提交都转换为 XServer 的按键与 Unicode keysym 注入，
 * 不依赖 Android 文本控件，也不会在单次提交后主动关闭连接。
 */
public class XServerInputConnection extends BaseInputConnection {
    private final XServer xServer;
    private final XServerTextInjector injector;
    private final View targetView;
    private String composingText = "";
    private boolean monitorCursorUpdates = false;
    private final Pointer.OnPointerMotionListener cursorMotionListener = new Pointer.OnPointerMotionListener() {
        @Override
        public void onPointerMove(short x, short y) {
            dispatchCursorAnchorInfo();
        }
    };

    public XServerInputConnection(View targetView, XServer xServer, XServerTextInjector injector) {
        super(targetView, true);
        this.targetView = targetView;
        this.xServer = xServer;
        this.injector = injector;
    }

    @Override
    public boolean commitText(CharSequence text, int newCursorPosition) {
        String next = text == null ? "" : text.toString();
        if (next.equals(composingText)) {
            composingText = "";
            return true;
        }
        int prefix = commonPrefixCodePoints(composingText, next);
        int remove = countCodePoints(composingText) - prefix;
        if (remove > 0) injector.backspace(remove);
        String suffix = substringByCodePoints(next, prefix);
        if (!suffix.isEmpty()) injector.typeText(suffix);
        composingText = "";
        return true;
    }

    @Override
    public boolean setComposingText(CharSequence text, int newCursorPosition) {
        String next = text == null ? "" : text.toString();
        int prefix = commonPrefixCodePoints(composingText, next);
        int remove = countCodePoints(composingText) - prefix;
        if (remove > 0) injector.backspace(remove);
        String suffix = substringByCodePoints(next, prefix);
        if (!suffix.isEmpty()) injector.typeText(suffix);
        composingText = next;
        return true;
    }

    @Override
    public boolean setComposingRegion(int start, int end) {
        return true;
    }

    @Override
    public boolean finishComposingText() {
        composingText = "";
        return true;
    }

    @Override
    public boolean deleteSurroundingText(int beforeLength, int afterLength) {
        int before = Math.max(0, beforeLength);
        if (before > 0) {
            int composingCount = countCodePoints(composingText);
            int fromComposing = Math.min(before, composingCount);
            if (fromComposing > 0) {
                composingText = substringByCodePoints(composingText, 0, composingCount - fromComposing);
                injector.backspace(fromComposing);
                before -= fromComposing;
            }
            if (before > 0) injector.backspace(before);
        }
        if (afterLength > 0) injector.delete(afterLength);
        return true;
    }

    @Override
    public boolean deleteSurroundingTextInCodePoints(int beforeLength, int afterLength) {
        return deleteSurroundingText(beforeLength, afterLength);
    }

    @Override
    public boolean sendKeyEvent(KeyEvent event) {
        if (event == null) return false;
        return xServer.keyboard.onKeyEvent(event);
    }

    @Override
    public boolean performEditorAction(int actionCode) {
        injector.pressKey(com.winlator.xserver.XKeycode.KEY_ENTER);
        return true;
    }

    @Override
    public boolean commitCompletion(CompletionInfo text) {
        if (text != null && text.getText() != null) return commitText(text.getText(), 1);
        return true;
    }

    @Override
    public boolean commitCorrection(CorrectionInfo correctionInfo) {
        if (correctionInfo != null && correctionInfo.getNewText() != null) return commitText(correctionInfo.getNewText(), 1);
        return true;
    }

    @Override
    public boolean commitContent(InputContentInfo inputContentInfo, int flags, android.os.Bundle opts) {
        return false;
    }

    @Override
    public boolean setSelection(int start, int end) {
        return true;
    }

    @Override
    public CharSequence getTextBeforeCursor(int length, int flags) {
        return "";
    }

    @Override
    public CharSequence getTextAfterCursor(int length, int flags) {
        return "";
    }

    @Override
    public CharSequence getSelectedText(int flags) {
        return "";
    }

    @Override
    public int getCursorCapsMode(int reqModes) {
        return 0;
    }

    @Override
    public ExtractedText getExtractedText(ExtractedTextRequest request, int flags) {
        ExtractedText extractedText = new ExtractedText();
        extractedText.text = "";
        extractedText.startOffset = 0;
        extractedText.partialStartOffset = -1;
        extractedText.partialEndOffset = -1;
        extractedText.selectionStart = 0;
        extractedText.selectionEnd = 0;
        return extractedText;
    }

    @Override
    public boolean beginBatchEdit() {
        return true;
    }

    @Override
    public boolean endBatchEdit() {
        return true;
    }

    @Override
    public boolean clearMetaKeyStates(int states) {
        return true;
    }

    @Override
    public boolean reportFullscreenMode(boolean enabled) {
        return true;
    }

    @Override
    public boolean requestCursorUpdates(int cursorUpdateMode) {
        boolean monitor = (cursorUpdateMode & 2) != 0;
        if (monitor != monitorCursorUpdates) {
            monitorCursorUpdates = monitor;
            if (monitor) xServer.pointer.addOnPointerMotionListener(cursorMotionListener);
            else xServer.pointer.removeOnPointerMotionListener(cursorMotionListener);
        }
        dispatchCursorAnchorInfo();
        return true;
    }

    /** 通过 CursorAnchorInfo 上报光标位置，让输入法候选窗跟随 Wine 窗口内的输入位置。 */
    private void dispatchCursorAnchorInfo() {
        if (!monitorCursorUpdates || targetView == null) return;
        GLRenderer renderer = xServer.getRenderer();
        ViewTransformation transformation = renderer != null ? renderer.getViewTransformation() : null;
        float viewX = xServer.pointer.getClampedX();
        float viewY = xServer.pointer.getClampedY();
        if (transformation != null) {
            viewX = transformation.toViewX(viewX);
            viewY = transformation.toViewY(viewY);
        }
        final float markerX = viewX;
        final float markerY = viewY;
        targetView.post(() -> {
            if (!monitorCursorUpdates || targetView.getWindowToken() == null) return;
            InputMethodManager imm = (InputMethodManager)targetView.getContext().getSystemService(android.content.Context.INPUT_METHOD_SERVICE);
            if (imm == null) return;
            // 设置插入标记等位置参数时，必须同时提供坐标变换矩阵，否则构建会抛异常。
            android.graphics.Matrix matrix = new android.graphics.Matrix();
            CursorAnchorInfo info = new CursorAnchorInfo.Builder()
                    .setMatrix(matrix)
                    .setInsertionMarkerLocation(markerX, markerY, markerY, markerY, CursorAnchorInfo.FLAG_HAS_VISIBLE_REGION)
                    .setSelectionRange(0, 0)
                    .build();
            imm.updateCursorAnchorInfo(targetView, info);
        });
    }

    @Override
    public void closeConnection() {
        monitorCursorUpdates = false;
        xServer.pointer.removeOnPointerMotionListener(cursorMotionListener);
    }

    private static int countCodePoints(String text) {
        if (text == null || text.isEmpty()) return 0;
        return text.codePointCount(0, text.length());
    }

    private static int commonPrefixCodePoints(String a, String b) {
        if (a == null) a = "";
        if (b == null) b = "";
        int countA = a.codePointCount(0, a.length());
        int countB = b.codePointCount(0, b.length());
        int limit = Math.min(countA, countB);
        int ia = 0;
        int ib = 0;
        int matched = 0;
        for (int i = 0; i < limit; i++) {
            int cpa = a.codePointAt(ia);
            int cpb = b.codePointAt(ib);
            if (cpa != cpb) break;
            ia += Character.charCount(cpa);
            ib += Character.charCount(cpb);
            matched++;
        }
        return matched;
    }

    private static String substringByCodePoints(String text, int startCodePoint) {
        if (text == null || text.isEmpty()) return "";
        int total = text.codePointCount(0, text.length());
        if (startCodePoint <= 0) return text;
        if (startCodePoint >= total) return "";
        int offset = text.offsetByCodePoints(0, startCodePoint);
        return text.substring(offset);
    }

    private static String substringByCodePoints(String text, int startCodePoint, int endCodePoint) {
        if (text == null || text.isEmpty()) return "";
        int total = text.codePointCount(0, text.length());
        int start = Math.max(0, Math.min(startCodePoint, total));
        int end = Math.max(start, Math.min(endCodePoint, total));
        if (start == end) return "";
        int startOffset = text.offsetByCodePoints(0, start);
        int endOffset = text.offsetByCodePoints(0, end);
        return text.substring(startOffset, endOffset);
    }
}
