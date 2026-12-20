package com.winlator.display;

import android.graphics.Rect;
import android.graphics.RectF;
import android.view.Gravity;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.Toast;

import androidx.core.view.GravityCompat;
import androidx.drawerlayout.widget.DrawerLayout;

import com.google.android.material.navigation.NavigationView;
import com.winlator.R;
import com.winlator.XServerDisplayActivity;
import com.winlator.container.Container;
import com.winlator.contentdialog.ContentDialog;
import com.winlator.core.AppUtils;
import com.winlator.core.UnitUtils;
import com.winlator.renderer.GLRenderer;
import com.winlator.widget.InputControlsView;
import com.winlator.widget.TouchpadView;
import com.winlator.widget.XServerView;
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
    private String pendingOpenTaskId = null;
    private boolean pendingExecFocus = false;
    private boolean desktopShellSuppressed = false;
    private boolean inputStateSaved = false;
    private boolean savedTouchpadEnabled = true;
    private boolean savedInputControlsVisible = false;
    private boolean savedCursorVisible = true;
    private WindowSlot currentSlot;
    private final RectF contentBounds = new RectF();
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

        applyModeVisuals();
        updateModeMenuTitle();
    }

    public XServerDisplayActivity getActivity() {
        return activity;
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

    public RectF getContentBounds() {
        int width = rootView.getWidth() > 0 ? rootView.getWidth() : AppUtils.getScreenWidth();
        int height = rootView.getHeight() > 0 ? rootView.getHeight() : AppUtils.getScreenHeight();
        int topBar = (int)UnitUtils.dpToPx(TaskHost.TOP_BAR_DP);
        contentBounds.set(0, 0, Math.max(1, width), Math.max(1, height - topBar));
        return new RectF(contentBounds);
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
        taskManager.bringTaskToFront(task);
        desktopShell.setStartMenuVisible(false);
        desktopShell.updateTaskbar();
        xServerView.requestRender();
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
            renderer.setDesktopBackgroundEnabled(!desktopShellSuppressed);
            if (!desktopShellSuppressed) desktopShell.setVisibility(View.VISIBLE);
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
        if (winHandler != null) winHandler.showDesktop();
        desktopShell.setStartMenuVisible(false);
        desktopShell.refresh();
        xServerView.requestRender();
    }

    public void stopTask(AppTask task) {
        if (task == null) return;
        if (task.taskId.equals(openTaskId)) closeTaskInternal(false);
        taskManager.stopTask(task);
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
        mode = newMode;
        desktopShellSuppressed = false;
        if (container != null) {
            container.setDisplayMode(mode);
            if (persist) container.saveData();
        }
        directory.rebuild();
        applyModeVisuals();
        updateModeMenuTitle();
        Toast.makeText(activity, activity.getString(mode == DisplayMode.DESKTOP ? R.string.mode_switched_desktop : R.string.mode_switched_mobile), Toast.LENGTH_SHORT).show();
    }

    private void applyModeVisuals() {
        if (mode == DisplayMode.DESKTOP) {
            boolean hadSavedInputState = inputStateSaved;
            restoreInputState();
            mobileLauncher.setVisibility(View.GONE);
            taskOverlay.setVisibility(openTaskId != null ? View.VISIBLE : View.GONE);
            desktopShell.setVisibility(openTaskId == null && !desktopShellSuppressed ? View.VISIBLE : View.GONE);
            desktopShell.refresh();
            if (openTaskId == null) {
                renderer.clearTaskFocus();
                renderer.setDesktopBackgroundEnabled(!desktopShellSuppressed);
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
        ContentDialog.prompt(activity, R.string.run_program, "", command -> launchCommand(command));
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
        if (mode == DisplayMode.MOBILE && mobileLauncher.getVisibility() == View.VISIBLE) {
            openDrawer();
            return true;
        }
        return false;
    }

    private boolean shouldDragWindowTitleBar(int virtualX, int virtualY) {
        if (mode != DisplayMode.DESKTOP || openTaskId != null || released) return false;
        if (desktopShell.getVisibility() != View.VISIBLE) return false;
        try (XLock lock = xServer.lock(XServer.Lockable.WINDOW_MANAGER)) {
            ArrayList<AppTask> tasks = taskManager.getRunningTasks();
            for (int i = tasks.size() - 1; i >= 0; i--) {
                AppTask task = tasks.get(i);
                for (int id : task.getWindowIds()) {
                    Window window = xServer.windowManager.getWindow(id);
                    if (window == null || window.isDesktopWindow() || !window.attributes.isMapped()) continue;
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
        desktopShell.updateTaskbar();
        if (mobileLauncher.getVisibility() == View.VISIBLE) mobileLauncher.refresh();
    }

    @Override
    public void onTaskRemoved(AppTask task) {
        if (released || task == null) return;
        if (task.taskId.equals(openTaskId)) closeTaskInternal(false);
        TaskHost host = hosts.remove(task.taskId);
        if (host != null) host.release();
        if (pendingOpenTaskId != null && pendingOpenTaskId.equals(task.taskId)) pendingOpenTaskId = null;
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
        if (openTaskId != null) closeTaskInternal(false);
        for (TaskHost host : hosts.values()) host.release();
        hosts.clear();
        taskManager.release();
        touchpadView.setDragInterceptor(null);
        touchpadView.setLongPressRightClickEnabled(false);
        rootView.removeView(desktopShell);
        rootView.removeView(mobileLauncher);
        rootView.removeView(taskOverlay);
    }
}