package com.winlator.page;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.appcompat.widget.Toolbar;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.winlator.R;

/**
 * 会话内全屏页面基类：覆盖在 Wine 画布之上，自带标题栏与底部操作栏，
 * 不触发外层 Activity 的暂停，容器和来宾进程继续运行。
 */
public abstract class SessionPage extends FrameLayout {
    private final Toolbar toolbar;
    private final FrameLayout content;
    private final LinearLayout bottomBar;
    private final View bottomDivider;
    private final TextView bottomText;
    private final LinearLayout bottomPanel;
    private final Button resetButton;
    private final Button cancelButton;
    private final Button confirmButton;
    private Runnable closeCallback;

    public SessionPage(android.content.Context context) {
        super(context);
        setLayoutParams(new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        LayoutInflater.from(context).inflate(R.layout.session_page, this, true);

        toolbar = findViewById(R.id.PageToolbar);
        content = findViewById(R.id.PageContent);
        bottomBar = findViewById(R.id.PageBottomBar);
        bottomDivider = findViewById(R.id.PageBottomDivider);
        bottomText = findViewById(R.id.PageBottomText);
        bottomPanel = findViewById(R.id.PageBottomPanel);
        resetButton = findViewById(R.id.PageReset);
        cancelButton = findViewById(R.id.PageCancel);
        confirmButton = findViewById(R.id.PageConfirm);

        toolbar.setNavigationIcon(R.drawable.icon_action_bar_back);
        toolbar.setNavigationOnClickListener((v) -> onBackPressed());
        cancelButton.setOnClickListener((v) -> onBackPressed());
        setOnApplyWindowInsetsListener((view, insets) -> {
            WindowInsetsCompat compatInsets = WindowInsetsCompat.toWindowInsetsCompat(insets);
            androidx.core.graphics.Insets bars = compatInsets.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return insets;
        });
    }

    public void setOnCloseCallback(Runnable closeCallback) {
        this.closeCallback = closeCallback;
    }

    protected void setPageTitle(int titleResId) {
        toolbar.setTitle(titleResId);
    }

    protected void setPageTitle(CharSequence title) {
        toolbar.setTitle(title);
    }

    protected Toolbar getToolbar() {
        return toolbar;
    }

    @Nullable
    protected View setPageContent(int layoutResId) {
        content.removeAllViews();
        View view = LayoutInflater.from(getContext()).inflate(layoutResId, content, false);
        content.addView(view, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        return view;
    }

    protected FrameLayout getPageContent() {
        return content;
    }

    protected void showBottomBar() {
        bottomBar.setVisibility(VISIBLE);
        bottomDivider.setVisibility(VISIBLE);
    }

    protected void configureConfirmButton(int textResId, Runnable action) {
        showBottomBar();
        confirmButton.setText(textResId);
        confirmButton.setVisibility(VISIBLE);
        confirmButton.setOnClickListener((v) -> action.run());
    }

    protected void configureCancelButton(int textResId) {
        showBottomBar();
        cancelButton.setText(textResId);
        cancelButton.setVisibility(VISIBLE);
    }

    protected void hideCancelButton() {
        cancelButton.setVisibility(GONE);
    }

    protected void configureResetButton(int textResId, Runnable action) {
        showBottomBar();
        resetButton.setText(textResId);
        resetButton.setVisibility(VISIBLE);
        resetButton.setOnClickListener((v) -> action.run());
    }

    protected void setBottomBarText(CharSequence text) {
        showBottomBar();
        bottomText.setText(text);
        bottomText.setVisibility(VISIBLE);
    }

    protected LinearLayout getBottomBarPanel() {
        showBottomBar();
        bottomPanel.setVisibility(VISIBLE);
        return bottomPanel;
    }

    protected void hideConfirmButton() {
        confirmButton.setVisibility(GONE);
    }


    /** 返回键或标题栏返回箭头触发；子类可覆盖做收尾处理。 */
    public void onBackPressed() {
        close();
    }

    /** 页面从宿主移除前调用，用于注销监听器和定时器。 */
    public void onClosed() {}

    public final void close() {
        if (closeCallback != null) closeCallback.run();
    }
}