package com.winlator.display;

import android.annotation.SuppressLint;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.ScrollView;
import android.widget.TextView;

import com.winlator.R;
import com.winlator.core.UnitUtils;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * 类桌面模式的 App 侧桌面壳：桌面图标、任务栏、开始菜单与启动 exe 入口。
 * 透明背景只占用可交互子区域，其余触摸继续落到下层触控板操作 Wine 窗口。
 */
@SuppressLint("ViewConstructor")
public class DesktopShellView extends FrameLayout {
    public static final int TASKBAR_HEIGHT_DP = 46;

    private final DisplayController controller;
    private final GridLayout iconGrid;
    private final LinearLayout taskbar;
    private final LinearLayout tasksContainer;
    private final TextView clockView;
    private final ScrollView startMenu;
    private final LinearLayout startMenuList;
    private final View scrim;

    private String selectedAppId = null;
    private String lastTapAppId = null;
    private long lastTapTime = 0;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable clockUpdater = new Runnable() {
        @Override
        public void run() {
            updateClock();
            handler.postDelayed(this, 30000);
        }
    };

    public DesktopShellView(DisplayController controller) {
        super(controller.getActivity());
        this.controller = controller;
        setLayoutParams(new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        setBackgroundColor(Color.TRANSPARENT);
        setClickable(false);
        setFocusable(false);

        iconGrid = new GridLayout(controller.getActivity());
        iconGrid.setColumnCount(3);
        iconGrid.setBackgroundColor(Color.TRANSPARENT);
        int gridMargin = (int)UnitUtils.dpToPx(10);
        LayoutParams gridParams = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        gridParams.gravity = Gravity.TOP | Gravity.START;
        gridParams.leftMargin = gridMargin;
        gridParams.topMargin = gridMargin;
        gridParams.bottomMargin = (int)UnitUtils.dpToPx(56);
        addView(iconGrid, gridParams);

        taskbar = new LinearLayout(controller.getActivity());
        taskbar.setOrientation(LinearLayout.HORIZONTAL);
        taskbar.setGravity(Gravity.CENTER_VERTICAL);
        taskbar.setBackgroundColor(0xCC10151B);
        taskbar.setPadding((int)UnitUtils.dpToPx(4), 0, (int)UnitUtils.dpToPx(4), 0);
        taskbar.setClickable(true);
        taskbar.setOnClickListener(v -> {});
        LayoutParams barParams = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (int)UnitUtils.dpToPx(TASKBAR_HEIGHT_DP));
        barParams.gravity = Gravity.BOTTOM;
        addView(taskbar, barParams);

        TextView startButton = createBarButton(controller.getActivity().getString(R.string.start_menu), 62, Color.WHITE);
        startButton.setTypeface(Typeface.DEFAULT_BOLD);
        startButton.setOnClickListener(v -> setStartMenuVisible(!isStartMenuVisible()));
        taskbar.addView(startButton);

        TextView homeButton = createBarButton(controller.getActivity().getString(R.string.show_desktop), 56, 0xFFE0E0E0);
        homeButton.setOnClickListener(v -> controller.showDesktop());
        taskbar.addView(homeButton);

        HorizontalScrollView taskScroll = new HorizontalScrollView(controller.getActivity());
        taskScroll.setHorizontalScrollBarEnabled(false);
        taskScroll.setBackgroundColor(Color.TRANSPARENT);
        tasksContainer = new LinearLayout(controller.getActivity());
        tasksContainer.setOrientation(LinearLayout.HORIZONTAL);
        tasksContainer.setGravity(Gravity.CENTER_VERTICAL);
        taskScroll.addView(tasksContainer, new HorizontalScrollView.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT));
        LinearLayout.LayoutParams scrollParams = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1.0f);
        taskbar.addView(taskScroll, scrollParams);

        clockView = createBarButton("", 58, 0xFFB0BEC5);
        clockView.setTypeface(Typeface.DEFAULT);
        taskbar.addView(clockView);

        TextView modeButton = createBarButton(controller.getActivity().getString(R.string.mode_to_mobile), 68, 0xFF90CAF9);
        modeButton.setOnClickListener(v -> controller.toggleMode());
        taskbar.addView(modeButton);

        TextView menuButton = createBarButton("≡", 40, Color.WHITE);
        menuButton.setTextSize(20);
        menuButton.setOnClickListener(v -> controller.openDrawer());
        taskbar.addView(menuButton);

        scrim = new View(controller.getActivity());
        scrim.setBackgroundColor(0x33000000);
        scrim.setClickable(true);
        scrim.setVisibility(GONE);
        scrim.setOnClickListener(v -> setStartMenuVisible(false));
        addView(scrim, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        startMenu = new ScrollView(controller.getActivity());
        startMenu.setBackgroundColor(0xEE1F252C);
        startMenu.setClickable(true);
        startMenu.setOnClickListener(v -> {});
        startMenu.setVisibility(GONE);
        startMenuList = new LinearLayout(controller.getActivity());
        startMenuList.setOrientation(LinearLayout.VERTICAL);
        int menuPad = (int)UnitUtils.dpToPx(8);
        startMenuList.setPadding(menuPad, menuPad, menuPad, menuPad);
        startMenu.addView(startMenuList, new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LayoutParams menuParams = new LayoutParams((int)UnitUtils.dpToPx(300), (int)Math.min(UnitUtils.dpToPx(420),
                controller.getActivity().getResources().getDisplayMetrics().heightPixels * 0.62f));
        menuParams.gravity = Gravity.BOTTOM | Gravity.START;
        menuParams.leftMargin = (int)UnitUtils.dpToPx(8);
        menuParams.bottomMargin = (int)UnitUtils.dpToPx(52);
        addView(startMenu, menuParams);
    }

    private TextView createBarButton(String text, int widthDp, int color) {
        TextView view = new TextView(controller.getActivity());
        view.setText(text);
        view.setTextColor(color);
        view.setTextSize(13);
        view.setGravity(Gravity.CENTER);
        view.setSingleLine(true);
        view.setPadding(4, 0, 4, 0);
        view.setLayoutParams(new LinearLayout.LayoutParams((int)UnitUtils.dpToPx(widthDp), ViewGroup.LayoutParams.MATCH_PARENT));
        return view;
    }

    public void setIconsVisible(boolean visible) {
        if (iconGrid != null) iconGrid.setVisibility(visible ? VISIBLE : GONE);
    }

    public boolean areIconsVisible() {
        return iconGrid != null && iconGrid.getVisibility() == VISIBLE;
    }

    public boolean isStartMenuVisible() {
        return startMenu != null && startMenu.getVisibility() == VISIBLE;
    }

    public void setStartMenuVisible(boolean visible) {
        if (visible) rebuildStartMenu();
        startMenu.setVisibility(visible ? VISIBLE : GONE);
        scrim.setVisibility(visible ? VISIBLE : GONE);
    }

    public boolean handleBack() {
        if (isStartMenuVisible()) {
            setStartMenuVisible(false);
            return true;
        }
        return false;
    }

    public void refresh() {
        rebuildIconGrid();
        rebuildStartMenu();
        updateTaskbar();
        updateClock();
    }

    private void rebuildIconGrid() {
        iconGrid.removeAllViews();
        ArrayList<AppDescriptor> apps = new ArrayList<>();
        AppDirectory directory = controller.getDirectory();
        ArrayList<AppDescriptor> favorites = directory.getFavoriteApps();
        ArrayList<AppDescriptor> external = directory.getExternalApps();
        for (AppDescriptor app : favorites) apps.add(app);
        for (AppDescriptor app : external) if (!apps.contains(app)) apps.add(app);
        if (apps.isEmpty()) apps.addAll(directory.getSystemApps());

        int cellWidth = (int)UnitUtils.dpToPx(78);
        int cellHeight = (int)UnitUtils.dpToPx(86);
        for (final AppDescriptor app : apps) {
            LinearLayout item = new LinearLayout(controller.getActivity());
            item.setOrientation(LinearLayout.VERTICAL);
            item.setGravity(Gravity.CENTER_HORIZONTAL);
            item.setPadding(4, 4, 4, 4);
            item.setClickable(true);
            item.setBackgroundColor(app.appId.equals(selectedAppId) ? 0x44FFFFFF : Color.TRANSPARENT);

            ImageView icon = new ImageView(controller.getActivity());
            icon.setImageResource(app.iconResId != 0 ? app.iconResId : R.drawable.icon_shortcut);
            int iconSize = (int)UnitUtils.dpToPx(40);
            item.addView(icon, new LinearLayout.LayoutParams(iconSize, iconSize));

            TextView label = new TextView(controller.getActivity());
            label.setText(app.name);
            label.setTextColor(Color.WHITE);
            label.setTextSize(11);
            label.setGravity(Gravity.CENTER);
            label.setMaxLines(2);
            label.setEllipsize(TextUtils.TruncateAt.END);
            label.setShadowLayer(3, 0, 1, 0xCC000000);
            item.addView(label, new LinearLayout.LayoutParams(cellWidth - 8, ViewGroup.LayoutParams.WRAP_CONTENT));

            item.setOnClickListener(v -> handleIconClick(app));
            item.setOnLongClickListener(v -> {
                showIconMenu(v, app);
                return true;
            });

            GridLayout.LayoutParams params = new GridLayout.LayoutParams();
            params.width = cellWidth;
            params.height = cellHeight;
            iconGrid.addView(item, params);
        }
    }

    private void handleIconClick(AppDescriptor app) {
        long now = System.currentTimeMillis();
        if (app.appId.equals(lastTapAppId) && now - lastTapTime < 420) {
            lastTapAppId = null;
            lastTapTime = 0;
            controller.launchApp(app);
        }
        else {
            lastTapAppId = app.appId;
            lastTapTime = now;
            selectedAppId = app.appId;
            rebuildIconGrid();
        }
    }

    private void showIconMenu(View anchor, final AppDescriptor app) {
        PopupMenu menu = new PopupMenu(controller.getActivity(), anchor);
        menu.getMenu().add(R.string.open_app);
        boolean favorite = controller.getDirectory().isFavorite(app.appId);
        menu.getMenu().add(favorite ? R.string.favorite_remove : R.string.favorite_add);
        menu.setOnMenuItemClickListener(item -> {
            if (item.getTitle().toString().equals(controller.getActivity().getString(R.string.open_app))) {
                controller.launchApp(app);
            }
            else {
                controller.toggleFavorite(app);
            }
            return true;
        });
        menu.show();
    }

    private void rebuildStartMenu() {
        if (startMenuList == null) return;
        startMenuList.removeAllViews();
        TextView title = new TextView(controller.getActivity());
        title.setText(R.string.start_menu_title);
        title.setTextColor(0xFF90CAF9);
        title.setTextSize(14);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        int pad = (int)UnitUtils.dpToPx(6);
        title.setPadding(pad, pad, pad, pad);
        startMenuList.addView(title);

        AppDirectory directory = controller.getDirectory();
        ArrayList<AppDescriptor> apps = new ArrayList<>();
        apps.addAll(directory.getSystemApps());
        apps.addAll(directory.getExternalApps());
        for (final AppDescriptor app : apps) {
            startMenuList.addView(createStartMenuAppRow(app));
        }

        View divider = new View(controller.getActivity());
        divider.setBackgroundColor(0x33FFFFFF);
        LinearLayout.LayoutParams dividerParams = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (int)UnitUtils.dpToPx(1));
        dividerParams.topMargin = pad;
        dividerParams.bottomMargin = pad;
        startMenuList.addView(divider, dividerParams);

        startMenuList.addView(createStartMenuActionRow(R.string.run_program, v -> {
            setStartMenuVisible(false);
            controller.promptRunProgram();
        }));
        startMenuList.addView(createStartMenuActionRow(R.string.switch_display_mode, v -> {
            setStartMenuVisible(false);
            controller.toggleMode();
        }));
        startMenuList.addView(createStartMenuActionRow(R.string.exit_container, v -> {
            setStartMenuVisible(false);
            controller.exitSession();
        }));
    }

    private LinearLayout createStartMenuAppRow(final AppDescriptor app) {
        LinearLayout row = new LinearLayout(controller.getActivity());
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding((int)UnitUtils.dpToPx(6), (int)UnitUtils.dpToPx(9), (int)UnitUtils.dpToPx(6), (int)UnitUtils.dpToPx(9));
        row.setClickable(true);
        row.setBackgroundColor(Color.TRANSPARENT);

        ImageView icon = new ImageView(controller.getActivity());
        icon.setImageResource(app.iconResId != 0 ? app.iconResId : R.drawable.icon_shortcut);
        int iconSize = (int)UnitUtils.dpToPx(24);
        row.addView(icon, new LinearLayout.LayoutParams(iconSize, iconSize));

        TextView name = new TextView(controller.getActivity());
        name.setText(app.name);
        name.setTextColor(Color.WHITE);
        name.setTextSize(14);
        name.setPadding((int)UnitUtils.dpToPx(10), 0, 0, 0);
        row.addView(name, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.0f));

        row.setOnClickListener(v -> {
            setStartMenuVisible(false);
            controller.launchApp(app);
        });
        row.setOnLongClickListener(v -> {
            showIconMenu(v, app);
            return true;
        });
        return row;
    }

    private LinearLayout createStartMenuActionRow(int titleRes, View.OnClickListener clickListener) {
        LinearLayout row = new LinearLayout(controller.getActivity());
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding((int)UnitUtils.dpToPx(6), (int)UnitUtils.dpToPx(10), (int)UnitUtils.dpToPx(6), (int)UnitUtils.dpToPx(10));
        row.setClickable(true);
        row.setBackgroundColor(Color.TRANSPARENT);
        TextView text = new TextView(controller.getActivity());
        text.setText(titleRes);
        text.setTextColor(0xFFE0E0E0);
        text.setTextSize(14);
        row.addView(text, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        row.setOnClickListener(clickListener);
        return row;
    }

    public void updateTaskbar() {
        if (tasksContainer == null) return;
        tasksContainer.removeAllViews();
        List<AppTask> tasks = controller.getTaskManager().getRunningTasks();
        for (final AppTask task : tasks) {
            TextView button = new TextView(controller.getActivity());
            String label = task.title != null && !task.title.isEmpty() ? task.title : task.app.name;
            if (label.length() > 10) label = label.substring(0, 9) + "…";
            button.setText(label);
            button.setTextSize(12);
            button.setTextColor(Color.WHITE);
            button.setSingleLine(true);
            button.setGravity(Gravity.CENTER);
            button.setPadding((int)UnitUtils.dpToPx(10), 0, (int)UnitUtils.dpToPx(10), 0);
            boolean active = controller.isTaskActive(task);
            boolean minimized = controller.isTaskMinimized(task);
            button.setBackgroundColor(active ? 0x553F6FA0 : 0x332F3A45);
            button.setTextColor(minimized ? 0xFF90A4AE : Color.WHITE);
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, (int)UnitUtils.dpToPx(34));
            params.rightMargin = (int)UnitUtils.dpToPx(4);
            tasksContainer.addView(button, params);
            button.setOnClickListener(v -> controller.focusTask(task));
            button.setOnLongClickListener(v -> {
                PopupMenu menu = new PopupMenu(controller.getActivity(), v);
                menu.getMenu().add(R.string.switch_task);
                if (!task.nativeTask) {
                    menu.getMenu().add(R.string.minimize_task);
                    menu.getMenu().add(R.string.close_task);
                }
                menu.setOnMenuItemClickListener(item -> {
                    String title = item.getTitle().toString();
                    if (title.equals(controller.getActivity().getString(R.string.close_task))) {
                        controller.stopTask(task);
                    }
                    else if (title.equals(controller.getActivity().getString(R.string.minimize_task))) {
                        controller.minimizeTask(task);
                    }
                    else {
                        controller.focusTask(task);
                    }
                    return true;
                });
                menu.show();
                return true;
            });
        }
    }

    private void updateClock() {
        if (clockView != null) {
            clockView.setText(new SimpleDateFormat("HH:mm", Locale.getDefault()).format(new Date()));
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        handler.removeCallbacks(clockUpdater);
        handler.post(clockUpdater);
    }

    @Override
    protected void onDetachedFromWindow() {
        handler.removeCallbacks(clockUpdater);
        super.onDetachedFromWindow();
    }
}