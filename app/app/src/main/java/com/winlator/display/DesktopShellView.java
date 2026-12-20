package com.winlator.display;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.res.AssetManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.ScrollView;
import android.widget.TextView;

import com.winlator.R;
import com.winlator.xserver.Pointer;

import java.io.InputStream;
import com.winlator.core.UnitUtils;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;

/**
 * 类桌面模式的 App 侧桌面壳：桌面图标、任务栏、开始菜单与启动 exe 入口。
 * 透明背景只占用可交互子区域，其余触摸继续落到下层触控板操作 Wine 窗口。
 */
@SuppressLint("ViewConstructor")
public class DesktopShellView extends FrameLayout {
    public static final int TASKBAR_HEIGHT_DP = ShellTokens.BAR_HEIGHT_DP;

    private final DisplayController controller;
    private final GridLayout iconGrid;
    private final LinearLayout taskbar;
    private final LinearLayout tasksContainer;
    private final TextView clockView;
    private final ScrollView startMenu;
    private final LinearLayout startMenuList;
    private final EditText searchInput;
    private final View scrim;
    private final CursorView cursorView;
    private Bitmap sourceWallpaper;
    private Pointer.OnPointerMotionListener pointerListener;
    private boolean activeTaskVisible;
    private boolean wallpaperVisible = true;
    private boolean touchActive;
    private boolean touchLongPressRight;
    private float touchStartX;
    private float touchStartY;
    private long touchStartTime;
    private final Runnable longPressRunnable = this::triggerLongPressRight;
    private static final long LONG_PRESS_MILLIS = 520;

    private String selectedAppId = null;
    private String lastTapAppId = null;
    private long lastTapTime = 0;
    private String searchQuery = "";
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

        setOnTouchListener(this::handleDesktopTouch);

        iconGrid = new GridLayout(controller.getActivity());
        iconGrid.setColumnCount(4);
        iconGrid.setBackgroundColor(Color.TRANSPARENT);
        int gridMargin = (int)UnitUtils.dpToPx(12);
        LayoutParams gridParams = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        gridParams.gravity = Gravity.TOP | Gravity.START;
        gridParams.leftMargin = gridMargin;
        gridParams.topMargin = gridMargin;
        gridParams.bottomMargin = (int)UnitUtils.dpToPx(TASKBAR_HEIGHT_DP + 12);
        addView(iconGrid, gridParams);
        iconGrid.setOnTouchListener(this::handleDesktopTouch);

        taskbar = new LinearLayout(controller.getActivity());
        taskbar.setOrientation(LinearLayout.HORIZONTAL);
        taskbar.setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable taskbarBackground = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{
                ShellTokens.BAR, 0xD912171D
        });
        taskbarBackground.setCornerRadii(new float[]{ShellTokens.dp(ShellTokens.PANEL_RADIUS_DP), ShellTokens.dp(ShellTokens.PANEL_RADIUS_DP), 0, 0, 0, 0, 0, 0});
        taskbar.setBackground(taskbarBackground);
        taskbar.setPadding((int)ShellTokens.dp(ShellTokens.SPACE_4), 0, (int)ShellTokens.dp(ShellTokens.SPACE_4), 0);
        taskbar.setClickable(true);
        taskbar.setOnClickListener(v -> {});
        LayoutParams barParams = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (int)ShellTokens.dp(TASKBAR_HEIGHT_DP));
        barParams.gravity = Gravity.BOTTOM;
        addView(taskbar, barParams);

        TextView startButton = createBarButton(controller.getActivity().getString(R.string.start_menu), 58, Color.WHITE);
        startButton.setTypeface(Typeface.DEFAULT_BOLD);
        startButton.setOnClickListener(v -> setStartMenuVisible(!isStartMenuVisible()));
        taskbar.addView(startButton);

        TextView homeButton = createBarButton(controller.getActivity().getString(R.string.show_desktop), 62, 0xFFE0E0E0);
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

        clockView = createBarButton("", 58, ShellTokens.TEXT_SECONDARY);
        clockView.setTypeface(Typeface.DEFAULT);
        taskbar.addView(clockView);

        TextView keyboardButton = createBarButton("⌨", 48, ShellTokens.TEXT_SECONDARY);
        keyboardButton.setContentDescription(controller.getActivity().getString(R.string.keyboard));
        keyboardButton.setOnClickListener(v -> controller.showKeyboard());
        taskbar.addView(keyboardButton);

        TextView modeButton = createBarButton(controller.getActivity().getString(R.string.mode_to_mobile), 68, ShellTokens.INDICATOR);
        modeButton.setOnClickListener(v -> controller.toggleMode());
        taskbar.addView(modeButton);

        TextView menuButton = createBarButton("≡", 40, ShellTokens.TEXT_PRIMARY);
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
        GradientDrawable menuBackground = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{0xEE1F252C, 0xEE161B21});
        menuBackground.setCornerRadius(ShellTokens.dp(ShellTokens.PANEL_RADIUS_DP));
        startMenu.setBackground(menuBackground);
        startMenu.setClickable(true);
        startMenu.setOnClickListener(v -> {});
        startMenu.setVisibility(GONE);

        LinearLayout menuRoot = new LinearLayout(controller.getActivity());
        menuRoot.setOrientation(LinearLayout.VERTICAL);
        searchInput = new EditText(controller.getActivity());
        searchInput.setHint(R.string.search_apps_hint);
        searchInput.setHintTextColor(0xFF9E9E9E);
        searchInput.setTextColor(Color.WHITE);
        searchInput.setTextSize(14);
        searchInput.setSingleLine(true);
        searchInput.setBackgroundColor(Color.parseColor("#232A31"));
        int searchPad = (int)UnitUtils.dpToPx(8);
        searchInput.setPadding(searchPad, (int)UnitUtils.dpToPx(6), searchPad, (int)UnitUtils.dpToPx(6));
        searchInput.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                searchQuery = s != null ? s.toString().trim().toLowerCase(Locale.ROOT) : "";
                rebuildStartMenu();
            }

            @Override
            public void afterTextChanged(Editable s) {}
        });
        LinearLayout.LayoutParams searchParams = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        searchParams.topMargin = (int)UnitUtils.dpToPx(10);
        searchParams.bottomMargin = (int)UnitUtils.dpToPx(8);
        menuRoot.addView(searchInput, searchParams);

        startMenuList = new LinearLayout(controller.getActivity());
        startMenuList.setOrientation(LinearLayout.VERTICAL);
        int menuPad = (int)UnitUtils.dpToPx(8);
        startMenuList.setPadding(menuPad, 0, menuPad, menuPad);
        menuRoot.addView(startMenuList, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        startMenu.addView(menuRoot, new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LayoutParams menuParams = new LayoutParams((int)UnitUtils.dpToPx(300), (int)Math.min(UnitUtils.dpToPx(420),
                controller.getActivity().getResources().getDisplayMetrics().heightPixels * 0.62f));
        menuParams.gravity = Gravity.BOTTOM | Gravity.START;
        menuParams.leftMargin = (int)UnitUtils.dpToPx(8);
        menuParams.bottomMargin = (int)UnitUtils.dpToPx(TASKBAR_HEIGHT_DP + 8);
        addView(startMenu, menuParams);

        cursorView = new CursorView(controller.getActivity());
        cursorView.setClickable(false);
        cursorView.setFocusable(false);
        addView(cursorView, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        pointerListener = new Pointer.OnPointerMotionListener() {
            @Override
            public void onPointerMove(short x, short y) {
                handler.post(cursorView::invalidate);
            }
        };
        controller.getXServer().pointer.addOnPointerMotionListener(pointerListener);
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

    private boolean handleDesktopTouch(View view, MotionEvent event) {
        int action = event.getActionMasked();
        if (activeTaskVisible) return false;
        if (event.isFromSource(InputDevice.SOURCE_MOUSE) && controller.handleExternalMouseEvent(event)) {
            return true;
        }
        switch (action) {
            case MotionEvent.ACTION_DOWN:
                touchActive = true;
                touchStartX = event.getX();
                touchStartY = event.getY();
                touchStartTime = System.currentTimeMillis();
                touchLongPressRight = false;
                controller.movePointerToScreenPoint(event.getX(), event.getY());
                scheduleLongPress();
                return true;
            case MotionEvent.ACTION_MOVE:
                if (!touchActive) return false;
                controller.movePointerToScreenPoint(event.getX(), event.getY());
                if (Math.hypot(event.getX() - touchStartX, event.getY() - touchStartY) > 10) {
                    cancelLongPressTimer();
                }
                return true;
            case MotionEvent.ACTION_UP:
                if (!touchActive) return false;
                cancelLongPressTimer();
                controller.movePointerToScreenPoint(event.getX(), event.getY());
                boolean isTap = System.currentTimeMillis() - touchStartTime < 200
                        && Math.hypot(event.getX() - touchStartX, event.getY() - touchStartY) < 10;
                if (!touchLongPressRight && isTap) {
                    controller.pressLeftButton();
                    handler.postDelayed(controller::releaseLeftButton, 30);
                }
                touchActive = false;
                return true;
            case MotionEvent.ACTION_CANCEL:
                cancelLongPressTimer();
                controller.releaseLeftButton();
                controller.releaseRightButton();
                touchActive = false;
                return true;
            default:
                return true;
        }
    }

    private void scheduleLongPress() {
        handler.removeCallbacks(longPressRunnable);
        handler.postDelayed(longPressRunnable, LONG_PRESS_MILLIS);
    }

    private void cancelLongPressTimer() {
        handler.removeCallbacks(longPressRunnable);
    }

    private void triggerLongPressRight() {
        touchLongPressRight = true;
        controller.pressRightButton();
        handler.postDelayed(controller::releaseRightButton, 50);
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
        if (visible) {
            rebuildStartMenu();
            startMenu.setVisibility(VISIBLE);
            scrim.setVisibility(VISIBLE);
            scrim.setAlpha(0f);
            scrim.animate().alpha(1f).setDuration(ShellAnimations.ENTER_MS).start();
            ShellAnimations.popIn(startMenu);
        }
        else {
            startMenu.animate().cancel();
            scrim.animate().cancel();
            startMenu.setVisibility(GONE);
            scrim.setVisibility(GONE);
        }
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
        setDesktopActive(controller.getDesktopActiveTaskId() != null);
    }

    public void setDesktopActive(boolean active) {
        activeTaskVisible = active;
        touchActive = false;
        cancelLongPressTimer();
    }

    public void setWallpaperVisible(boolean visible) {
        wallpaperVisible = visible;
        if (visible) loadWallpaper();
    }

    private void loadWallpaper() {
        if (!wallpaperVisible) return;
        android.util.DisplayMetrics metrics = controller.getActivity().getResources().getDisplayMetrics();
        final int targetWidth = Math.max(1, metrics.widthPixels);
        final int targetHeight = Math.max(1, metrics.heightPixels);
        new Thread(() -> {
            Bitmap source = sourceWallpaper;
            if (source == null) {
                source = decodeWallpaper(targetWidth, targetHeight);
                sourceWallpaper = source;
            }
            final Bitmap croppedSource = centerCrop(source, targetWidth, targetHeight);
            if (croppedSource != null) {
                handler.post(() -> controller.setWallpaperBitmap(croppedSource));
            }
        }).start();
    }

    private Bitmap decodeWallpaper(int targetWidth, int targetHeight) {
        InputStream boundsStream = null;
        InputStream imageStream = null;
        try {
            AssetManager assets = controller.getActivity().getAssets();
            boundsStream = assets.open("wallpapers/w11_dark.jpg");
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeStream(boundsStream, null, bounds);

            int sampleSize = 1;
            int targetShortSide = Math.max(1, Math.min(targetWidth, targetHeight) * 2);
            while (Math.min(bounds.outWidth, bounds.outHeight) / sampleSize > targetShortSide) {
                sampleSize *= 2;
            }
            imageStream = assets.open("wallpapers/w11_dark.jpg");
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inSampleSize = sampleSize;
            return BitmapFactory.decodeStream(imageStream, null, options);
        }
        catch (Exception ignored) {
            return null;
        }
        finally {
            closeStream(boundsStream);
            closeStream(imageStream);
        }
    }

    private Bitmap centerCrop(Bitmap source, int targetWidth, int targetHeight) {
        if (source == null || targetWidth <= 0 || targetHeight <= 0) return null;
        float targetAspect = (float)targetWidth / targetHeight;
        int sourceWidth = source.getWidth();
        int sourceHeight = source.getHeight();
        float sourceAspect = (float)sourceWidth / sourceHeight;
        int cropWidth = sourceWidth;
        int cropHeight = sourceHeight;
        if (sourceAspect > targetAspect) {
            cropWidth = Math.round(sourceHeight * targetAspect);
        }
        else {
            cropHeight = Math.round(sourceWidth / targetAspect);
        }
        cropWidth = Math.min(cropWidth, sourceWidth);
        cropHeight = Math.min(cropHeight, sourceHeight);
        int cropX = (sourceWidth - cropWidth) / 2;
        int cropY = (sourceHeight - cropHeight) / 2;
        return Bitmap.createBitmap(source, cropX, cropY, cropWidth, cropHeight);
    }

    private static void closeStream(InputStream stream) {
        if (stream != null) {
            try {
                stream.close();
            }
            catch (Exception ignored) {}
        }
    }

    private void rebuildIconGrid() {
        iconGrid.removeAllViews();
        LinkedHashSet<AppDescriptor> ordered = new LinkedHashSet<>();
        AppDirectory directory = controller.getDirectory();
        ordered.addAll(directory.getFavoriteApps());
        for (AppDescriptor app : directory.getRecentApps()) {
            if (!app.isInternal()) ordered.add(app);
        }
        ordered.addAll(directory.getExternalApps());
        if (ordered.isEmpty()) ordered.addAll(directory.getSystemApps());

        int screenWidth = controller.getActivity().getResources().getDisplayMetrics().widthPixels;
        int cellWidthDp = 84;
        int columns = Math.max(4, Math.min(8, Math.round((float) screenWidth / ShellTokens.dp(cellWidthDp))));
        iconGrid.setColumnCount(columns);

        int cellWidth = (int)ShellTokens.dp(cellWidthDp);
        int cellHeight = (int)ShellTokens.dp(92);
        for (final AppDescriptor app : ordered) {
            LinearLayout item = new LinearLayout(controller.getActivity());
            item.setOrientation(LinearLayout.VERTICAL);
            item.setGravity(Gravity.CENTER_HORIZONTAL);
            item.setPadding((int)ShellTokens.dp(ShellTokens.SPACE_4), (int)ShellTokens.dp(ShellTokens.SPACE_8),
                    (int)ShellTokens.dp(ShellTokens.SPACE_4), (int)ShellTokens.dp(ShellTokens.SPACE_8));
            item.setClickable(true);
            item.setSelected(app.appId.equals(selectedAppId));
            item.setBackgroundResource(R.drawable.app_icon_cell_background);

            AppIconView icon = new AppIconView(controller.getActivity());
            icon.setApp(app, directory, ShellTokens.ICON_DESKTOP_DP, true);
            item.addView(icon, new LinearLayout.LayoutParams(
                    (int)ShellTokens.dp(ShellTokens.ICON_DESKTOP_DP), (int)ShellTokens.dp(ShellTokens.ICON_DESKTOP_DP)));

            TextView label = new TextView(controller.getActivity());
            label.setText(app.name);
            label.setTextColor(Color.WHITE);
            label.setTextSize(11);
            label.setGravity(Gravity.CENTER);
            label.setMaxLines(2);
            label.setEllipsize(TextUtils.TruncateAt.END);
            label.setShadowLayer(3, 0, 1, 0xCC000000);
            label.setPadding(0, (int)UnitUtils.dpToPx(4), 0, 0);
            item.addView(label, new LinearLayout.LayoutParams(cellWidth - 12, ViewGroup.LayoutParams.WRAP_CONTENT));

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
        AppDirectory directory = controller.getDirectory();
        List<AppDescriptor> favoriteApps = filter(directory.getFavoriteApps());
        List<AppDescriptor> systemApps = filter(directory.getSystemApps());
        List<AppDescriptor> internalApps = filter(directory.getInternalApps());
        List<AppDescriptor> externalApps = filter(directory.getExternalApps());

        if (!favoriteApps.isEmpty()) {
            startMenuList.addView(createSectionHeader(R.string.tab_favorites));
            for (AppDescriptor app : favoriteApps) startMenuList.addView(createStartMenuAppRow(app));
        }
        if (!systemApps.isEmpty()) {
            startMenuList.addView(createSectionHeader(R.string.tab_system));
            for (AppDescriptor app : systemApps) startMenuList.addView(createStartMenuAppRow(app));
        }
        if (!internalApps.isEmpty()) {
            startMenuList.addView(createSectionHeader(R.string.builtin_apps));
            for (AppDescriptor app : internalApps) startMenuList.addView(createStartMenuAppRow(app));
        }
        if (!externalApps.isEmpty()) {
            startMenuList.addView(createSectionHeader(R.string.tab_external));
            for (AppDescriptor app : externalApps) startMenuList.addView(createStartMenuAppRow(app));
        }
        if (favoriteApps.isEmpty() && systemApps.isEmpty() && internalApps.isEmpty() && externalApps.isEmpty()) {
            TextView empty = new TextView(controller.getActivity());
            empty.setText(R.string.no_apps_found);
            empty.setTextColor(0xFF9E9E9E);
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(0, (int)UnitUtils.dpToPx(20), 0, (int)UnitUtils.dpToPx(20));
            startMenuList.addView(empty);
        }

        View divider = new View(controller.getActivity());
        divider.setBackgroundColor(0x33FFFFFF);
        LinearLayout.LayoutParams dividerParams = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (int)UnitUtils.dpToPx(1));
        dividerParams.topMargin = (int)UnitUtils.dpToPx(8);
        dividerParams.bottomMargin = (int)UnitUtils.dpToPx(8);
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

    private List<AppDescriptor> filter(List<AppDescriptor> apps) {
        ArrayList<AppDescriptor> result = new ArrayList<>();
        if (apps == null) return result;
        for (AppDescriptor app : apps) {
            if (searchQuery.isEmpty() || app.name.toLowerCase(Locale.ROOT).contains(searchQuery)
                    || app.appId.toLowerCase(Locale.ROOT).contains(searchQuery)
                    || app.executable.toLowerCase(Locale.ROOT).contains(searchQuery)
                    || app.wmClass.toLowerCase(Locale.ROOT).contains(searchQuery)) {
                result.add(app);
            }
        }
        return result;
    }

    private TextView createSectionHeader(int titleRes) {
        TextView section = new TextView(controller.getActivity());
        section.setText(titleRes);
        section.setTextColor(ShellTokens.TEXT_SECONDARY);
        section.setTextSize(12);
        section.setTypeface(Typeface.DEFAULT_BOLD);
        section.setPadding((int)ShellTokens.dp(ShellTokens.SPACE_8), (int)ShellTokens.dp(ShellTokens.SPACE_12),
                (int)ShellTokens.dp(ShellTokens.SPACE_8), (int)ShellTokens.dp(ShellTokens.SPACE_4));
        return section;
    }

    private LinearLayout createStartMenuAppRow(final AppDescriptor app) {
        LinearLayout row = new LinearLayout(controller.getActivity());
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding((int)ShellTokens.dp(ShellTokens.SPACE_12), (int)ShellTokens.dp(ShellTokens.SPACE_8),
                (int)ShellTokens.dp(ShellTokens.SPACE_12), (int)ShellTokens.dp(ShellTokens.SPACE_8));
        row.setClickable(true);
        row.setBackgroundResource(R.drawable.app_icon_cell_background);

        AppIconView icon = new AppIconView(controller.getActivity());
        icon.setApp(app, controller.getDirectory(), 28, true);
        row.addView(icon, new LinearLayout.LayoutParams((int)ShellTokens.dp(28), (int)ShellTokens.dp(28)));

        TextView name = new TextView(controller.getActivity());
        name.setText(app.name);
        name.setTextColor(ShellTokens.TEXT_PRIMARY);
        name.setTextSize(14);
        name.setPadding((int)ShellTokens.dp(ShellTokens.SPACE_12), 0, 0, 0);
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
        row.setPadding((int)ShellTokens.dp(ShellTokens.SPACE_12), (int)ShellTokens.dp(ShellTokens.SPACE_12),
                (int)ShellTokens.dp(ShellTokens.SPACE_12), (int)ShellTokens.dp(ShellTokens.SPACE_12));
        row.setClickable(true);
        row.setBackgroundResource(R.drawable.app_icon_cell_background);
        TextView text = new TextView(controller.getActivity());
        text.setText(titleRes);
        text.setTextColor(ShellTokens.TEXT_SECONDARY);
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
            boolean active = controller.isTaskActive(task);
            boolean minimized = controller.isTaskMinimized(task);

            LinearLayout capsule = new LinearLayout(controller.getActivity());
            capsule.setOrientation(LinearLayout.VERTICAL);
            capsule.setGravity(Gravity.CENTER_HORIZONTAL);
            int horizontalPadding = (int)ShellTokens.dp(ShellTokens.SPACE_8);
            capsule.setPadding(horizontalPadding, (int)ShellTokens.dp(ShellTokens.SPACE_4),
                    horizontalPadding, (int)ShellTokens.dp(2));
            capsule.setBackground(ShellTokens.rounded(
                    active ? ShellTokens.ACTIVE_STRONG : ShellTokens.INACTIVE, ShellTokens.TASK_RADIUS_DP));

            LinearLayout content = new LinearLayout(controller.getActivity());
            content.setOrientation(LinearLayout.HORIZONTAL);
            content.setGravity(Gravity.CENTER_VERTICAL);
            capsule.addView(content, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, (int)ShellTokens.dp(ShellTokens.TASK_HEIGHT_DP - 8)));

            AppIconView icon = new AppIconView(controller.getActivity());
            icon.setApp(task.app, controller.getDirectory(), ShellTokens.ICON_TASKBAR_DP - 2, false);
            content.addView(icon, new LinearLayout.LayoutParams(
                    (int)ShellTokens.dp(ShellTokens.ICON_TASKBAR_DP - 2),
                    (int)ShellTokens.dp(ShellTokens.ICON_TASKBAR_DP - 2)));

            TextView button = new TextView(controller.getActivity());
            String label = task.title != null && !task.title.isEmpty() ? task.title : task.app.name;
            if (label.length() > 12) label = label.substring(0, 11) + "…";
            button.setText(label);
            button.setTextSize(12);
            button.setTextColor(minimized ? ShellTokens.TEXT_DISABLED :
                    active ? ShellTokens.TEXT_PRIMARY : ShellTokens.TEXT_SECONDARY);
            button.setSingleLine(true);
            button.setGravity(Gravity.CENTER);
            button.setPadding((int)ShellTokens.dp(ShellTokens.SPACE_8), 0, 0, 0);
            content.addView(button, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            View indicator = new View(controller.getActivity());
            int indicatorColor = minimized ? 0x33FFFFFF : active ? ShellTokens.INDICATOR : 0x66B8C2CC;
            indicator.setBackgroundColor(indicatorColor);
            LinearLayout.LayoutParams indicatorParams = new LinearLayout.LayoutParams(
                    active ? (int)ShellTokens.dp(24) : (int)ShellTokens.dp(12), (int)ShellTokens.dp(3));
            indicatorParams.topMargin = (int)ShellTokens.dp(2);
            capsule.addView(indicator, indicatorParams);

            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, (int)ShellTokens.dp(ShellTokens.TASK_HEIGHT_DP + 6));
            params.rightMargin = (int)ShellTokens.dp(ShellTokens.SPACE_4);
            tasksContainer.addView(capsule, params);
            capsule.setOnClickListener(v -> controller.focusTask(task));
            capsule.setOnLongClickListener(v -> {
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

        int pinnedCount = 0;
        for (AppDescriptor app : controller.getDirectory().getFavoriteApps()) {
            if (pinnedCount >= 5) break;
            boolean alreadyRunning = false;
            for (AppTask task : tasks) {
                if (task.app != null && app.appId.equals(task.app.appId)) {
                    alreadyRunning = true;
                    break;
                }
            }
            if (alreadyRunning) continue;

            LinearLayout capsule = new LinearLayout(controller.getActivity());
            capsule.setOrientation(LinearLayout.HORIZONTAL);
            capsule.setGravity(Gravity.CENTER_VERTICAL);
            int horizontalPadding = (int)ShellTokens.dp(ShellTokens.SPACE_8);
            capsule.setPadding(horizontalPadding, (int)ShellTokens.dp(ShellTokens.SPACE_4),
                    horizontalPadding, (int)ShellTokens.dp(ShellTokens.SPACE_4));
            capsule.setBackground(ShellTokens.rounded(ShellTokens.INACTIVE, ShellTokens.TASK_RADIUS_DP));

            AppIconView icon = new AppIconView(controller.getActivity());
            icon.setApp(app, controller.getDirectory(), ShellTokens.ICON_TASKBAR_DP - 2, false);
            capsule.addView(icon, new LinearLayout.LayoutParams(
                    (int)ShellTokens.dp(ShellTokens.ICON_TASKBAR_DP - 2),
                    (int)ShellTokens.dp(ShellTokens.ICON_TASKBAR_DP - 2)));

            TextView label = new TextView(controller.getActivity());
            label.setText(app.name);
            label.setTextSize(12);
            label.setTextColor(ShellTokens.TEXT_SECONDARY);
            label.setSingleLine(true);
            label.setPadding((int)ShellTokens.dp(ShellTokens.SPACE_8), 0, 0, 0);
            capsule.addView(label, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, (int)ShellTokens.dp(ShellTokens.TASK_HEIGHT_DP + 6));
            params.rightMargin = (int)ShellTokens.dp(ShellTokens.SPACE_4);
            tasksContainer.addView(capsule, params);
            capsule.setOnClickListener(v -> controller.launchApp(app));
            pinnedCount++;
        }
    }

    private void updateClock() {
        if (clockView != null) {
            clockView.setText(new SimpleDateFormat("HH:mm", Locale.getDefault()).format(new Date()));
        }
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        loadWallpaper();
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        handler.removeCallbacks(clockUpdater);
        handler.post(clockUpdater);
        controller.centerPointerIfNeeded();
        loadWallpaper();
        cursorView.invalidate();
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        handler.removeCallbacks(clockUpdater);
        cancelLongPressTimer();
        if (pointerListener != null) controller.getXServer().pointer.removeOnPointerMotionListener(pointerListener);
    }

    private class CursorView extends View {
        private final Bitmap cursorBitmap;
        private final Paint bitmapPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final RectF destination = new RectF();

        CursorView(Context context) {
            super(context);
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inScaled = false;
            cursorBitmap = BitmapFactory.decodeResource(getResources(), R.drawable.cursor, options);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            if (cursorBitmap == null) return;
            float[] point = controller.getPointerScreenPoint();
            float scale = controller.getCursorScale();
            destination.set(point[0], point[1],
                    point[0] + cursorBitmap.getWidth() * scale,
                    point[1] + cursorBitmap.getHeight() * scale);
            canvas.drawBitmap(cursorBitmap, null, destination, bitmapPaint);
        }
    }
}
