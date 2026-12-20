package com.winlator.display;

import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Rect;
import android.graphics.RectF;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.MenuItem;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.AutoCompleteTextView;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.Toast;

import androidx.core.view.GravityCompat;
import androidx.drawerlayout.widget.DrawerLayout;

import com.google.android.material.navigation.NavigationView;
import com.winlator.R;
import com.winlator.XServerDisplayActivity;
import com.winlator.container.Container;
import com.winlator.core.AppUtils;
import com.winlator.core.UnitUtils;
import com.winlator.renderer.GLRenderer;
import com.winlator.renderer.ViewTransformation;
import com.winlator.widget.InputControlsView;
import com.winlator.widget.TouchpadView;
import com.winlator.widget.XServerView;
import com.winlator.widget.XTextInput;
import com.winlator.winhandler.WinEnums;
import com.winlator.winhandler.WinHandler;
import com.winlator.xserver.Window;
import com.winlator.xserver.XLock;
import com.winlator.xserver.XServer;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;

/**
 * 显示会话控制器：统一协调类桌面模式与移动端简化模式的展示层。
 * 两套模式共用同一套容器会话、Wine 进程、XServer 窗口树、应用目录、任务模型与输入源，
 * 切换模式只改变上层视图与渲染聚焦，不重启会话。
 */
public class DisplayController implements AppTaskManager.Listener {
    private static final int TITLE_BAR_HIT_HEIGHT = 32;

    private final XServerDisplayActivity activity;
    private final FrameLayout rootView;
    private final XServer xServer;
    private final XServerView xServerView;
    private final GLRenderer renderer;
    private final TouchpadView touchpadView;
    private final InputControlsView inputControlsView;
    private final Container container;
    private final WinHandler winHandler;

    private final LayoutPolicy layoutPolicy = new SingleWindowFullscreenPolicy();
    private final AppDirectory directory;
    private final AppTaskManager taskManager;
    private final DesktopShellView desktopShell;
    private final MobileLauncherView mobileLauncher;
    private final FrameLayout taskOverlay;
    private final LinkedHashMap<String, TaskHost> hosts = new LinkedHashMap<>();

    private DisplayMode mode;
    private String openTaskId = null;
    private String desktopActiveTaskId = null;
    private String pendingOpenTaskId = null;
    private boolean pendingExecFocus = false;
    private boolean desktopShellSuppressed = false;
    private boolean inputStateSaved = false;
    private boolean savedTouchpadEnabled = true;
    private boolean savedInputControlsVisible = false;
    private boolean savedCursorVisible = true;
    private WindowSlot currentSlot;
    private final RectF contentBounds = new RectF();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private int windowTransitionToken;
    private boolean released = false;

    public DisplayController(XServerDisplayActivity activity, FrameLayout rootView, XServer xServer,
                             XServerView xServerView, GLRenderer renderer, TouchpadView touchpadView,
                             InputControlsView inputControlsView, Container container, WinHandler winHandler) {
        this.activity = activity;
        this.rootView = rootView;
        this.xServer = xServer;
        this.xServerView = xServerView;
        this.renderer = renderer;
        this.touchpadView = touchpadView;
        this.inputControlsView = inputControlsView;
        this.container = container;
        this.winHandler = winHandler;
        this.mode = container != null ? container.getDisplayMode() : DisplayMode.DESKTOP;

        this.directory = new AppDirectory(activity, container);
        this.taskManager = new AppTaskManager(activity, container, xServer, winHandler, renderer, directory);
        this.taskManager.addListener(this);

        desktopShell = new DesktopShellView(this);
        desktopShell.setVisibility(View.GONE);
        rootView.addView(desktopShell);

        mobileLauncher = new MobileLauncherView(this);
        mobileLauncher.setVisibility(View.GONE);
        rootView.addView(mobileLauncher);

        taskOverlay = new FrameLayout(activity);
        taskOverlay.setBackgroundColor(0x00000000);
        taskOverlay.setVisibility(View.GONE);
        rootView.addView(taskOverlay, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        touchpadView.setDragInterceptor(this::shouldDragWindowTitleBar);
        touchpadView.setLongPressRightClickEnabled(true);
        touchpadView.setTextInputTrigger(this::onDesktopWineTap);

        applyModeVisuals();
        updateModeMenuTitle();
    }

    public XServerDisplayActivity getActivity() {
        return activity;
    }

    public void setWallpaperBitmap(android.graphics.Bitmap wallpaper) {
        renderer.setWallpaperBitmap(wallpaper);
    }

    public XServer getXServer() {
        return xServer;
    }

    public Container getContainer() {
        return container;
    }

    public WinHandler getWinHandler() {
        return winHandler;
    }

    public AppDirectory getDirectory() {
        return directory;
    }

    public AppTaskManager getTaskManager() {
        return taskManager;
    }

    public LayoutPolicy getLayoutPolicy() {
        return layoutPolicy;
    }

    public DisplayMode getMode() {
        return mode;
    }

    public String getOpenTaskId() {
        return openTaskId;
    }

    public String getDesktopActiveTaskId() {
        return desktopActiveTaskId;
    }

    public boolean isTaskActive(AppTask task) {
        if (task == null) return false;
        return task.taskId.equals(openTaskId) || task.taskId.equals(desktopActiveTaskId);
    }

    public boolean isTaskMinimized(AppTask task) {
        return task != null && !task.nativeTask && task.minimized;
    }

    public DesktopWindowState getDesktopWindowState() {
        if (mode != DisplayMode.DESKTOP || desktopActiveTaskId == null) return DesktopWindowState.DESKTOP;
        AppTask active = taskManager.getTask(desktopActiveTaskId);
        return active != null && active.minimized ? DesktopWindowState.MINIMIZED : DesktopWindowState.ACTIVE;
    }

    public RectF getContentBounds() {
        int width = rootView.getWidth() > 0 ? rootView.getWidth() : AppUtils.getScreenWidth();
        int height = rootView.getHeight() > 0 ? rootView.getHeight() : AppUtils.getScreenHeight();
        if (mode == DisplayMode.DESKTOP && !desktopShellSuppressed) {
            int taskbar = (int)UnitUtils.dpToPx(DesktopShellView.TASKBAR_HEIGHT_DP);
            contentBounds.set(0, 0, Math.max(1, width), Math.max(1, height - taskbar));
        }
        else {
            int topBar = (int)UnitUtils.dpToPx(TaskHost.TOP_BAR_DP);
            contentBounds.set(0, 0, Math.max(1, width), Math.max(1, height - topBar));
        }
        return new RectF(contentBounds);
    }

    /** 桌面空白区域按绝对坐标定位指针，避免触控板增量模型导致指针不跟手。 */
    public void movePointerToScreenPoint(float screenX, float screenY) {
        if (touchpadView != null) touchpadView.movePointerToScreenPoint(screenX, screenY);
    }

    public void pressLeftButton() {
        if (touchpadView != null) touchpadView.pressLeftButton();
    }

    public void releaseLeftButton() {
        if (touchpadView != null) touchpadView.releaseLeftButton();
    }

    public void pressRightButton() {
        if (touchpadView != null) touchpadView.pressRightButton();
    }

    public void releaseRightButton() {
        if (touchpadView != null) touchpadView.releaseRightButton();
    }

    public boolean handleExternalMouseEvent(MotionEvent event) {
        return touchpadView != null && touchpadView.onExternalMouseEvent(event);
    }

    /** 首次进入桌面时把指针放到虚拟屏幕中心，避免停在左上角。 */
    public void centerPointerIfNeeded() {
        if (xServer.pointer.getX() == 0 && xServer.pointer.getY() == 0) {
            xServer.pointer.setPosition(xServer.screenInfo.width / 2, xServer.screenInfo.height / 2);
        }
    }

    public float getCursorScale() {
        return renderer.getCursorScale();
    }

    /** 将 XServer 指针虚拟坐标换算为当前根视图上的屏幕坐标，视口规则与触控板 xform 保持一致。 */
    public float[] getPointerScreenPoint() {
        int width = rootView.getWidth() > 0 ? rootView.getWidth() : AppUtils.getScreenWidth();
        int height = rootView.getHeight() > 0 ? rootView.getHeight() : AppUtils.getScreenHeight();
        int inset = renderer.getContentBottomInset();
        int innerWidth = xServer.screenInfo.width;
        int innerHeight = xServer.screenInfo.height;
        float availableHeight = Math.max(1, height - inset);
        ViewTransformation transformation = new ViewTransformation();
        transformation.update(width, Math.round(availableHeight), innerWidth, innerHeight);
        short virtualX = xServer.pointer.getClampedX();
        short virtualY = xServer.pointer.getClampedY();
        if (renderer.isFullscreen()) {
            return new float[]{virtualX * transformation.aspect, virtualY * transformation.aspect};
        }
        return new float[]{
                transformation.viewOffsetX + virtualX * transformation.aspect,
                transformation.viewOffsetY + virtualY * transformation.aspect
        };
    }

    public void setInitialShellSuppressed(boolean suppressed) {
        this.desktopShellSuppressed = suppressed;
        applyModeVisuals();
        updateModeMenuTitle();
    }

    public void launchApp(AppDescriptor app) {
        if (app == null || released) return;
        AppTask task = taskManager.launch(app);
        if (task == null) return;
        if (task.hasWindows() || task.nativeTask) {
            focusOrOpenTask(task);
        }
        else {
            pendingOpenTaskId = task.taskId;
        }
        refreshLaunchers(false);
    }

    public void focusTask(AppTask task) {
        if (task == null || released) return;
        if (task.taskId.equals(openTaskId)) return;
        if (mode == DisplayMode.DESKTOP && !task.nativeTask && task.taskId.equals(desktopActiveTaskId) && !task.minimized) {
            taskManager.bringTaskToFront(task);
            xServerView.requestRender();
            return;
        }
        focusOrOpenTask(task);
    }

    public void setAutoOpenNextTask(boolean enabled) {
        pendingExecFocus = enabled;
    }

    private void focusOrOpenTask(AppTask task) {
        if (task == null) return;
        if (mode == DisplayMode.MOBILE || task.nativeTask) {
            openTask(task);
            return;
        }
        if (openTaskId != null) closeTaskInternal(false);
        desktopActiveTaskId = task.taskId;
        if (task.minimized && winHandler != null && !task.nativeTask) {
            for (int id : task.getWindowIds()) {
                Window window = windowById(id);
                if (window != null) winHandler.showWindow(window.getHandle(), WinEnums.SW_RESTORE);
            }
        }
        task.minimized = false;
        cancelWindowExitAnimation();
        taskManager.bringTaskToFront(task);
        desktopShell.setStartMenuVisible(false);
        desktopShell.setIconsVisible(false);
        desktopShell.setDesktopActive(true);
        updateDesktopHiddenWindows();
        desktopShell.updateTaskbar();
        playWindowEnterAnimation();
        xServerView.requestRender();
    }

    private void playWindowEnterAnimation() {
        if (mode != DisplayMode.DESKTOP || desktopShellSuppressed) return;
        ShellAnimations.reset(xServerView);
        ShellAnimations.enter(xServerView);
    }

    private void cancelWindowExitAnimation() {
        windowTransitionToken++;
        ShellAnimations.reset(xServerView);
    }

    private void playWindowExitAnimation(Runnable afterVisual) {
        if (mode != DisplayMode.DESKTOP || desktopShellSuppressed) {
            if (afterVisual != null) afterVisual.run();
            return;
        }
        final int token = ++windowTransitionToken;
        ShellAnimations.minimize(xServerView);
        mainHandler.postDelayed(() -> {
            if (token != windowTransitionToken) return;
            ShellAnimations.reset(xServerView);
            if (afterVisual != null) afterVisual.run();
        }, ShellAnimations.EXIT_MS);
    }

    private void updateDesktopHiddenWindows() {
        if (mode != DisplayMode.DESKTOP || desktopShellSuppressed) {
            renderer.clearHiddenWindowIds();
            return;
        }
        ArrayList<Integer> hidden = new ArrayList<>();
        for (AppTask task : taskManager.getRunningTasks()) {
            if (task.nativeTask || !task.minimized) continue;
            for (int id : task.getWindowIds()) hidden.add(id);
        }
        if (hidden.isEmpty()) {
            renderer.clearHiddenWindowIds();
            return;
        }
        int[] ids = new int[hidden.size()];
        for (int i = 0; i < ids.length; i++) ids[i] = hidden.get(i);
        renderer.setHiddenWindowIds(ids);
    }

    private void applyWorkspaceInset() {
        int inset = (mode == DisplayMode.DESKTOP && !desktopShellSuppressed)
                ? (int)UnitUtils.dpToPx(DesktopShellView.TASKBAR_HEIGHT_DP) : 0;
        renderer.setContentBottomInset(inset);
        touchpadView.setContentBottomInset(inset);
    }

    private void updateDesktopShellPresentation() {
        boolean desktopShellVisible = mode == DisplayMode.DESKTOP && !desktopShellSuppressed;
        desktopShell.setWallpaperVisible(desktopShellVisible);
        renderer.setTransparentBackground(desktopShellVisible);
        renderer.setDesktopBackgroundEnabled(false);
    }

    public void openTask(AppTask task) {
        if (task == null || released) return;
        if (!task.nativeTask && !task.hasWindows()) return;
        if (openTaskId != null && !openTaskId.equals(task.taskId)) closeTaskInternal(false);

        TaskHost host = hosts.get(task.taskId);
        if (host == null) {
            host = task.usesNativePage() ? new NativeTaskHost(this, task) : new WineTaskHost(this, task);
            hosts.put(task.taskId, host);
        }
        taskOverlay.removeAllViews();
        taskOverlay.addView(host.getView(), new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        taskOverlay.setVisibility(View.VISIBLE);
        taskOverlay.setClickable(true);

        desktopShell.setVisibility(View.GONE);
        mobileLauncher.setVisibility(View.GONE);

        enterImmersiveInputMode();
        openTaskId = task.taskId;
        task.state = AppTask.State.RUNNING;
        task.lastActiveTime = System.currentTimeMillis();
        if (pendingOpenTaskId != null && pendingOpenTaskId.equals(task.taskId)) pendingOpenTaskId = null;
        pendingExecFocus = false;

        if (!task.nativeTask) {
            taskManager.bringTaskToFront(task);
            updateTaskSlot(task, host);
        }
        else {
            host.updateSlot(task, null);
        }
        host.show();
        if (mode == DisplayMode.MOBILE && host instanceof WineTaskHost) {
            View inputView = ((WineTaskHost)host).getInputView();
            if (inputView != null) inputView.requestFocus();
        }
        desktopShell.updateTaskbar();
    }

    private void updateTaskSlot(AppTask task, TaskHost host) {
        if (task == null || host == null || task.nativeTask) return;
        WindowSlot slot = layoutPolicy.layout(task, getContentBounds(), xServer.screenInfo.width, xServer.screenInfo.height, xServer);
        currentSlot = slot;
        host.updateSlot(task, slot);
        applyWineFocus(task, slot);
    }

    private void applyWineFocus(AppTask task, WindowSlot slot) {
        if (task == null || slot == null) return;
        List<Integer> ids = task.getWindowIds();
        if (ids.isEmpty()) {
            renderer.clearTaskFocus();
            return;
        }
        int[] array = new int[ids.size()];
        for (int i = 0; i < array.length; i++) array[i] = ids.get(i);
        int topOffset = (int)UnitUtils.dpToPx(TaskHost.TOP_BAR_DP);
        Rect screenRect = new Rect(
                Math.round(slot.screenRect.left),
                topOffset + Math.round(slot.screenRect.top),
                Math.round(slot.screenRect.right),
                topOffset + Math.round(slot.screenRect.bottom));
        renderer.setTaskFocus(array, new Rect(slot.virtualRect), screenRect);
    }

    public void onFloatingDrag(AppTask task, float dx, float dy) {
        if (task == null || currentSlot == null || !task.taskId.equals(openTaskId)) return;
        WindowSlot moved = layoutPolicy.moveFloatingSlot(task, currentSlot, dx, dy, getContentBounds());
        if (moved == null || moved == currentSlot) return;
        currentSlot = moved;
        TaskHost host = hosts.get(task.taskId);
        if (host != null) host.updateSlot(task, moved);
        applyWineFocus(task, moved);
    }

    public void onTaskBack() {
        if (openTaskId != null) {
            closeTaskInternal(true);
        }
        else if (mode == DisplayMode.MOBILE) {
            openDrawer();
        }
    }

    public void closeTask() {
        closeTaskInternal(true);
    }

    private void closeTaskInternal(boolean refreshUi) {
        if (openTaskId == null) return;
        AppTask task = taskManager.getTask(openTaskId);
        TaskHost host = hosts.get(openTaskId);
        if (host != null) {
            host.capturePreview();
            host.hide();
            taskOverlay.removeView(host.getView());
        }
        if (task != null) {
            if (task.nativeTask) {
                task.state = AppTask.State.BACKGROUND;
                task.lastActiveTime = System.currentTimeMillis();
            }
            else if (pendingOpenTaskId != null && pendingOpenTaskId.equals(task.taskId)) {
                pendingOpenTaskId = null;
            }
        }
        openTaskId = null;
        currentSlot = null;
        renderer.clearTaskFocus();
        taskOverlay.setVisibility(View.GONE);
        taskOverlay.removeAllViews();

        if (mode == DisplayMode.DESKTOP) {
            restoreInputState();
            updateDesktopShellPresentation();
            if (!desktopShellSuppressed) desktopShell.setVisibility(View.VISIBLE);
            desktopShell.setIconsVisible(desktopActiveTaskId == null);
            desktopShell.setDesktopActive(desktopActiveTaskId != null);
            updateDesktopHiddenWindows();
            desktopShell.refresh();
        }
        else {
            renderer.setDesktopBackgroundEnabled(false);
            mobileLauncher.setVisibility(View.VISIBLE);
            directory.rebuild();
            mobileLauncher.refresh();
        }
        if (refreshUi) {
            desktopShell.updateTaskbar();
        }
    }

    public void showDesktop() {
        if (mode != DisplayMode.DESKTOP) return;
        if (openTaskId != null) closeTaskInternal(false);
        desktopActiveTaskId = null;
        for (AppTask task : taskManager.getRunningTasks()) {
            if (!task.nativeTask) task.minimized = true;
        }
        desktopShell.setStartMenuVisible(false);
        desktopShell.setIconsVisible(!desktopShellSuppressed);
        desktopShell.setDesktopActive(false);
        desktopShell.updateTaskbar();
        playWindowExitAnimation(() -> {
            if (winHandler != null) winHandler.showDesktop();
            updateDesktopHiddenWindows();
            xServerView.requestRender();
        });
        desktopShell.refresh();
        xServerView.requestRender();
    }

    public void minimizeTask(AppTask task) {
        if (task == null || released) return;
        if (mode != DisplayMode.DESKTOP) {
            if (task.taskId.equals(openTaskId)) closeTaskInternal(true);
            return;
        }
        task.minimized = true;
        if (task.taskId.equals(desktopActiveTaskId)) desktopActiveTaskId = null;
        desktopShell.setStartMenuVisible(false);
        desktopShell.setIconsVisible(desktopActiveTaskId == null);
        desktopShell.setDesktopActive(false);
        desktopShell.updateTaskbar();
        playWindowExitAnimation(() -> {
            if (winHandler != null && !task.nativeTask) {
                for (int id : task.getWindowIds()) {
                    Window window = windowById(id);
                    if (window != null) winHandler.showWindow(window.getHandle(), WinEnums.SW_MINIMIZE);
                }
            }
            updateDesktopHiddenWindows();
            xServerView.requestRender();
        });
        xServerView.requestRender();
    }

    private Window windowById(int id) {
        try (XLock lock = xServer.lock(XServer.Lockable.WINDOW_MANAGER)) {
            return xServer.windowManager.getWindow(id);
        }
    }

    public void stopTask(AppTask task) {
        if (task == null) return;
        if (task.taskId.equals(openTaskId)) closeTaskInternal(false);
        if (task.taskId.equals(desktopActiveTaskId)) {
            desktopActiveTaskId = null;
            cancelWindowExitAnimation();
        }
        taskManager.stopTask(task);
        desktopShell.setIconsVisible(desktopActiveTaskId == null);
        desktopShell.setDesktopActive(desktopActiveTaskId != null);
        updateDesktopHiddenWindows();
        desktopShell.updateTaskbar();
        refreshLaunchers(false);
    }

    public void toggleFavorite(AppDescriptor app) {
        if (app == null) return;
        boolean favorite = directory.toggleFavorite(app.appId);
        String message = activity.getString(favorite ? R.string.favorite_added : R.string.favorite_removed);
        Toast.makeText(activity, message, Toast.LENGTH_SHORT).show();
        refreshLaunchers(false);
    }

    public void toggleMode() {
        setMode(mode == DisplayMode.DESKTOP ? DisplayMode.MOBILE : DisplayMode.DESKTOP, true);
    }

    public void setMode(DisplayMode newMode, boolean persist) {
        if (newMode == null) newMode = DisplayMode.DESKTOP;
        if (newMode == mode) return;
        if (openTaskId != null) closeTaskInternal(false);
        restoreInputState();
        if (renderer.isTaskFocusMode()) renderer.clearTaskFocus();
        desktopActiveTaskId = null;
        mode = newMode;
        desktopShellSuppressed = false;
        if (container != null) {
            container.setDisplayMode(mode);
            if (persist) container.saveData();
        }
        if (mode == DisplayMode.DESKTOP) {
            for (AppTask task : taskManager.getRunningTasks()) {
                if (!task.nativeTask) task.minimized = true;
            }
            if (winHandler != null) winHandler.showDesktop();
        }
        directory.rebuild();
        applyModeVisuals();
        updateModeMenuTitle();
        Toast.makeText(activity, activity.getString(mode == DisplayMode.DESKTOP ? R.string.mode_switched_desktop : R.string.mode_switched_mobile), Toast.LENGTH_SHORT).show();
    }

    private void applyModeVisuals() {
        applyWorkspaceInset();
        updateDesktopShellPresentation();
        if (mode == DisplayMode.DESKTOP) {
            boolean hadSavedInputState = inputStateSaved;
            restoreInputState();
            mobileLauncher.setVisibility(View.GONE);
            taskOverlay.setVisibility(openTaskId != null ? View.VISIBLE : View.GONE);
            desktopShell.setVisibility(openTaskId == null && !desktopShellSuppressed ? View.VISIBLE : View.GONE);
            desktopShell.setIconsVisible(!desktopShellSuppressed && desktopActiveTaskId == null);
            desktopShell.refresh();
            if (openTaskId == null) {
                renderer.clearTaskFocus();
                updateDesktopHiddenWindows();
                if (!hadSavedInputState) {
                    renderer.setCursorVisible(true);
                    touchpadView.setEnabled(true);
                }
                touchpadView.setLongPressRightClickEnabled(true);
            }
        }
        else {
            desktopShell.setVisibility(View.GONE);
            taskOverlay.setVisibility(openTaskId != null ? View.VISIBLE : View.GONE);
            mobileLauncher.setVisibility(openTaskId == null ? View.VISIBLE : View.GONE);
            mobileLauncher.refresh();
            renderer.setDesktopBackgroundEnabled(false);
            renderer.clearHiddenWindowIds();
            if (openTaskId == null) {
                renderer.clearTaskFocus();
                enterImmersiveInputMode();
            }
        }
    }

    private void enterImmersiveInputMode() {
        saveInputState();
        touchpadView.setEnabled(false);
        inputControlsView.setVisibility(View.GONE);
        renderer.setCursorVisible(false);
    }

    private void saveInputState() {
        if (inputStateSaved) return;
        inputStateSaved = true;
        savedTouchpadEnabled = touchpadView.isEnabled();
        savedInputControlsVisible = inputControlsView != null && inputControlsView.getVisibility() == View.VISIBLE;
        savedCursorVisible = renderer.isCursorVisible();
    }

    private void restoreInputState() {
        if (!inputStateSaved) return;
        inputStateSaved = false;
        touchpadView.setEnabled(savedTouchpadEnabled);
        if (inputControlsView != null) inputControlsView.setVisibility(savedInputControlsVisible ? View.VISIBLE : View.GONE);
        renderer.setCursorVisible(savedCursorVisible);
    }

    private void updateModeMenuTitle() {
        NavigationView navigationView = activity.findViewById(R.id.NavigationView);
        if (navigationView == null) return;
        MenuItem item = navigationView.getMenu().findItem(R.id.menu_item_display_mode);
        if (item != null) {
            item.setTitle(mode == DisplayMode.DESKTOP ? R.string.switch_to_mobile_mode : R.string.switch_to_desktop_mode);
        }
    }

    public void openDrawer() {
        DrawerLayout drawer = activity.findViewById(R.id.DrawerLayout);
        if (drawer != null) drawer.openDrawer(GravityCompat.START);
    }

    public void promptRunProgram() {
        LinearLayout container = new LinearLayout(activity);
        container.setOrientation(LinearLayout.VERTICAL);
        int padding = (int) ShellTokens.dp(ShellTokens.SPACE_16);
        container.setPadding(padding, padding, padding, 0);

        AutoCompleteTextView input = new AutoCompleteTextView(activity);
        input.setHint(R.string.run_command_hint);
        input.setSingleLine(true);
        input.setAdapter(new ArrayAdapter<>(activity, android.R.layout.simple_dropdown_item_1line, getRunHistory()));
        container.addView(input, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        AlertDialog dialog = new AlertDialog.Builder(activity)
                .setTitle(R.string.run_program)
                .setView(container)
                .setPositiveButton(android.R.string.ok, (d, which) -> executeRunCommand(input.getText().toString()))
                .setNegativeButton(android.R.string.cancel, null)
                .create();
        input.setOnEditorActionListener((v, actionId, event) -> {
            executeRunCommand(input.getText().toString());
            dialog.dismiss();
            return true;
        });
        dialog.show();
        input.requestFocus();
    }

    private ArrayList<String> getRunHistory() {
        SharedPreferences preferences = activity.getSharedPreferences("shell_run_history", Context.MODE_PRIVATE);
        String stored = preferences.getString("commands", "");
        ArrayList<String> result = new ArrayList<>();
        if (stored == null || stored.isEmpty()) return result;
        for (String command : stored.split("\n")) {
            String trimmed = command.trim();
            if (!trimmed.isEmpty() && !result.contains(trimmed)) result.add(trimmed);
            if (result.size() >= 12) break;
        }
        return result;
    }

    private void saveRunCommand(String command) {
        ArrayList<String> history = getRunHistory();
        history.remove(command);
        history.add(0, command);
        while (history.size() > 12) history.remove(history.size() - 1);
        activity.getSharedPreferences("shell_run_history", Context.MODE_PRIVATE)
                .edit()
                .putString("commands", android.text.TextUtils.join("\n", history))
                .apply();
    }

    private void executeRunCommand(String rawCommand) {
        if (rawCommand == null) return;
        String command = rawCommand.trim();
        if (command.isEmpty()) return;
        saveRunCommand(command);
        String lower = command.toLowerCase(java.util.Locale.ROOT);
        if (lower.startsWith("http://") || lower.startsWith("https://")) {
            try {
                activity.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(command)));
            }
            catch (Exception e) {
                Toast.makeText(activity, R.string.run_url_failed, Toast.LENGTH_SHORT).show();
            }
            return;
        }
        launchCommand(command);
    }

    public void launchCommand(String command) {
        if (command == null || command.trim().isEmpty()) return;
        pendingExecFocus = true;
        if (winHandler != null) winHandler.exec(command.trim());
        refreshLaunchers(false);
    }

    public void exitSession() {
        activity.exitFromDisplay();
    }

    public boolean handleBackPressed() {
        if (openTaskId != null) {
            closeTaskInternal(true);
            return true;
        }
        if (mode == DisplayMode.DESKTOP && desktopShell.getVisibility() == View.VISIBLE && desktopShell.handleBack()) {
            return true;
        }
        if (mode == DisplayMode.DESKTOP && desktopActiveTaskId != null) {
            AppTask active = taskManager.getTask(desktopActiveTaskId);
            if (active != null) minimizeTask(active);
            else {
                desktopActiveTaskId = null;
                desktopShell.setIconsVisible(true);
                updateDesktopHiddenWindows();
                desktopShell.updateTaskbar();
            }
            return true;
        }
        if (mode == DisplayMode.MOBILE && mobileLauncher.getVisibility() == View.VISIBLE) {
            openDrawer();
            return true;
        }
        return false;
    }

    public void onDesktopWineTap(int virtualX, int virtualY) {
        if (released || mode != DisplayMode.DESKTOP || desktopShellSuppressed) return;
        int pointerX = xServer.pointer.getClampedX();
        int pointerY = xServer.pointer.getClampedY();
        AppTask tappedTask = findTaskAtPoint(pointerX, pointerY);
        if (tappedTask == null) tappedTask = findTaskAtPoint(virtualX, virtualY);
        if (tappedTask == null) return;
        if (!tappedTask.taskId.equals(desktopActiveTaskId) || tappedTask.minimized) {
            desktopActiveTaskId = tappedTask.taskId;
            tappedTask.minimized = false;
            desktopShell.setIconsVisible(false);
            desktopShell.setDesktopActive(true);
            updateDesktopHiddenWindows();
            desktopShell.updateTaskbar();
            playWindowEnterAnimation();
        }
        if (!tappedTask.nativeTask) requestTextInput(true);
    }

    public void onMobileWineTap(AppTask task) {
        if (released || mode != DisplayMode.MOBILE) return;
        if (openTaskId == null) return;
        if (task != null && !task.taskId.equals(openTaskId)) return;
        requestTextInput(true);
    }

    public boolean requestTextInput(boolean showKeyboard) {
        if (released) return false;
        View target = null;
        if (mode == DisplayMode.MOBILE) {
            if (openTaskId != null) {
                TaskHost host = hosts.get(openTaskId);
                if (host instanceof WineTaskHost) target = ((WineTaskHost)host).getInputView();
            }
        }
        else if (openTaskId == null) {
            target = inputControlsView != null && inputControlsView.getVisibility() == View.VISIBLE ? inputControlsView : touchpadView;
        }
        if (target == null) return false;
        if (showKeyboard) XTextInput.showSoftKeyboard(target);
        else {
            target.setFocusableInTouchMode(true);
            target.requestFocus();
        }
        return true;
    }

    public boolean showKeyboard() {
        return requestTextInput(true);
    }

    private AppTask findTaskAtPoint(int virtualX, int virtualY) {
        try (XLock lock = xServer.lock(XServer.Lockable.WINDOW_MANAGER)) {
            Window pointWindow = xServer.windowManager.findPointWindow((short)virtualX, (short)virtualY);
            if (pointWindow == null) return null;
            Window top = pointWindow.getAppTopLevelWindow();
            if (top == null || top == xServer.windowManager.rootWindow || top.isWineShellWindow()) return null;
            return taskManager.getTaskForWindow(top.id);
        }
    }

    private boolean shouldDragWindowTitleBar(int virtualX, int virtualY) {
        if (mode != DisplayMode.DESKTOP || openTaskId != null || released) return false;
        if (desktopShellSuppressed || desktopShell.getVisibility() != View.VISIBLE) return false;
        try (XLock lock = xServer.lock(XServer.Lockable.WINDOW_MANAGER)) {
            ArrayList<AppTask> tasks = taskManager.getRunningTasks();
            for (int i = tasks.size() - 1; i >= 0; i--) {
                AppTask task = tasks.get(i);
                if (task.minimized) continue;
                for (int id : task.getWindowIds()) {
                    Window window = xServer.windowManager.getWindow(id);
                    if (window == null || window.isWineShellWindow() || !window.attributes.isMapped()) continue;
                    int x = window.getRootX();
                    int y = window.getRootY();
                    int w = window.getWidth();
                    int h = window.getHeight();
                    if (w <= 0 || h <= 0) continue;
                    if (virtualX >= x && virtualX < x + w && virtualY >= y && virtualY < y + Math.min(h, TITLE_BAR_HIT_HEIGHT)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private void refreshLaunchers(boolean rebuildDirectory) {
        if (released) return;
        if (rebuildDirectory) directory.rebuild();
        if (desktopShell.getVisibility() == View.VISIBLE) desktopShell.refresh();
        if (mobileLauncher.getVisibility() == View.VISIBLE) mobileLauncher.refresh();
    }

    // ---------- AppTaskManager.Listener ----------

    @Override
    public void onTaskAdded(AppTask task) {
        if (released || task == null) return;
        if (pendingOpenTaskId != null && pendingOpenTaskId.equals(task.taskId) && task.hasWindows()) {
            pendingOpenTaskId = null;
            focusOrOpenTask(task);
        }
        else if (pendingExecFocus && !task.nativeTask) {
            pendingExecFocus = false;
            focusOrOpenTask(task);
        }
        updateDesktopHiddenWindows();
        refreshLaunchers(false);
        desktopShell.updateTaskbar();
    }

    @Override
    public void onTaskUpdated(AppTask task) {
        if (released || task == null) return;
        if (task.taskId.equals(openTaskId)) {
            TaskHost host = hosts.get(task.taskId);
            if (host != null) {
                if (!task.nativeTask) updateTaskSlot(task, host);
                else host.updateSlot(task, null);
            }
        }
        updateDesktopHiddenWindows();
        desktopShell.updateTaskbar();
        if (mobileLauncher.getVisibility() == View.VISIBLE) mobileLauncher.refresh();
    }

    @Override
    public void onTaskRemoved(AppTask task) {
        if (released || task == null) return;
        if (task.taskId.equals(openTaskId)) closeTaskInternal(false);
        if (task.taskId.equals(desktopActiveTaskId)) desktopActiveTaskId = null;
        TaskHost host = hosts.remove(task.taskId);
        if (host != null) host.release();
        if (pendingOpenTaskId != null && pendingOpenTaskId.equals(task.taskId)) pendingOpenTaskId = null;
        desktopShell.setIconsVisible(!desktopShellSuppressed && desktopActiveTaskId == null);
        updateDesktopHiddenWindows();
        refreshLaunchers(false);
        desktopShell.updateTaskbar();
    }

    @Override
    public void onTaskWindowsChanged(AppTask task, boolean geometryChanged) {
        if (released || task == null) return;
        if (pendingOpenTaskId != null && pendingOpenTaskId.equals(task.taskId) && task.hasWindows()) {
            pendingOpenTaskId = null;
            focusOrOpenTask(task);
            return;
        }
        if (task.taskId.equals(openTaskId)) {
            if (task.nativeTask) return;
            if (!task.hasWindows()) {
                closeTaskInternal(true);
                return;
            }
            TaskHost host = hosts.get(task.taskId);
            if (host != null && geometryChanged) updateTaskSlot(task, host);
        }
        if (task.taskId.equals(desktopActiveTaskId) && !task.hasWindows()) {
            desktopActiveTaskId = null;
            desktopShell.setIconsVisible(!desktopShellSuppressed);
            desktopShell.setDesktopActive(false);
        }
        updateDesktopHiddenWindows();
        desktopShell.updateTaskbar();
        if (mobileLauncher.getVisibility() == View.VISIBLE) mobileLauncher.refresh();
    }

    @Override
    public void onTaskPreview(AppTask task) {
        if (released) return;
        if (mobileLauncher.getVisibility() == View.VISIBLE) mobileLauncher.refresh();
    }

    public void requestTaskPreview(AppTask task) {
        taskManager.requestPreview(task);
    }

    public void release() {
        if (released) return;
        released = true;
        windowTransitionToken++;
        mainHandler.removeCallbacksAndMessages(null);
        if (openTaskId != null) closeTaskInternal(false);
        for (TaskHost host : hosts.values()) host.release();
        hosts.clear();
        taskManager.release();
        touchpadView.setDragInterceptor(null);
        touchpadView.setTextInputTrigger(null);
        touchpadView.setLongPressRightClickEnabled(false);
        touchpadView.setContentBottomInset(0);
        renderer.setContentBottomInset(0);
        renderer.clearHiddenWindowIds();
        xServer.getTextInjector().clear();
        rootView.removeView(desktopShell);
        rootView.removeView(mobileLauncher);
        rootView.removeView(taskOverlay);
    }
}