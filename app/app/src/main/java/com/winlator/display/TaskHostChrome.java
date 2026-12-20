package com.winlator.display;

import android.graphics.Color;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.winlator.R;
import com.winlator.core.UnitUtils;

/** 任务宿主共用的顶部操作条：返回、应用图标与标题、打开主菜单。 */
abstract class TaskHostChrome {
    final DisplayController controller;
    final AppTask task;
    final FrameLayout root;
    final FrameLayout content;
    final TextView titleView;

    TaskHostChrome(DisplayController controller, AppTask task) {
        this.controller = controller;
        this.task = task;
        this.root = new FrameLayout(controller.getActivity());
        root.setLayoutParams(new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        root.setBackgroundColor(Color.TRANSPARENT);

        int topBarHeight = (int)UnitUtils.dpToPx(TaskHost.TOP_BAR_DP);

        LinearLayout topBar = new LinearLayout(controller.getActivity());
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setBackgroundColor(0xCC11151A);
        topBar.setPadding((int)UnitUtils.dpToPx(4), 0, (int)UnitUtils.dpToPx(4), 0);
        FrameLayout.LayoutParams topBarParams = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, topBarHeight);
        topBarParams.gravity = Gravity.TOP;
        root.addView(topBar, topBarParams);

        TextView backButton = new TextView(controller.getActivity());
        backButton.setText("←");
        backButton.setTextColor(Color.WHITE);
        backButton.setTextSize(22);
        backButton.setGravity(Gravity.CENTER);
        backButton.setOnClickListener(v -> controller.onTaskBack());
        LinearLayout.LayoutParams buttonParams = new LinearLayout.LayoutParams((int)UnitUtils.dpToPx(42), ViewGroup.LayoutParams.MATCH_PARENT);
        topBar.addView(backButton, buttonParams);

        ImageView iconView = new ImageView(controller.getActivity());
        iconView.setImageResource(task.app.iconResId != 0 ? task.app.iconResId : R.drawable.icon_container);
        LinearLayout.LayoutParams iconParams = new LinearLayout.LayoutParams((int)UnitUtils.dpToPx(24), (int)UnitUtils.dpToPx(24));
        iconParams.leftMargin = (int)UnitUtils.dpToPx(4);
        iconParams.rightMargin = (int)UnitUtils.dpToPx(8);
        topBar.addView(iconView, iconParams);

        titleView = new TextView(controller.getActivity());
        titleView.setText(task.title);
        titleView.setTextColor(Color.WHITE);
        titleView.setTextSize(15);
        titleView.setSingleLine(true);
        titleView.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.0f);
        topBar.addView(titleView, titleParams);

        TextView menuButton = new TextView(controller.getActivity());
        menuButton.setText("≡");
        menuButton.setTextColor(Color.WHITE);
        menuButton.setTextSize(22);
        menuButton.setGravity(Gravity.CENTER);
        menuButton.setOnClickListener(v -> controller.openDrawer());
        topBar.addView(menuButton, new LinearLayout.LayoutParams((int)UnitUtils.dpToPx(42), ViewGroup.LayoutParams.MATCH_PARENT));

        content = new FrameLayout(controller.getActivity());
        FrameLayout.LayoutParams contentParams = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        contentParams.topMargin = topBarHeight;
        root.addView(content, contentParams);
    }

    void updateTitle() {
        if (titleView != null && task.title != null) titleView.setText(task.title);
    }
}