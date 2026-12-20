package com.winlator.display;

import android.graphics.Bitmap;
import android.os.Handler;
import android.os.Looper;

import com.winlator.R;
import com.winlator.XServerDisplayActivity;
import com.winlator.container.Container;
import com.winlator.core.ImageUtils;
import com.winlator.renderer.GLRenderer;
import com.winlator.winhandler.WinHandler;
import com.winlator.xserver.Drawable;
import com.winlator.xserver.Window;
import com.winlator.xserver.WindowManager;
import com.winlator.xserver.XLock;
import com.winlator.xserver.XServer;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * 会话级任务管理：跟踪应用启动与关闭、X11 窗口到任务的归属、窗口几何变化以及预览快照。
 * 两套显示模式共用这里的任务模型与窗口数据，只在上层以不同方式呈现。
 */
public class AppTaskManager implements WindowManager.OnWindowModificationListener {
    public interface Listener {
        default void onTaskAdded(AppTask task) {}

        default void onTaskUpdated(AppTask task) {}

        default void onTaskRemoved(AppTask task) {}

        default void onTaskWindowsChanged(AppTask task, boolean geometryChanged) {}

        default void onTaskPreview(AppTask task) {}
    }

    private static final long LAUNCH_TIMEOUT_MS = 15000;
    private static final long PREVIEW_INTERVAL_MS = 3500;

    private final XServerDisplayActivity activity;
    private final Container container;
    private final XServer xServer;
    private final WinHandler winHandler;
    private final GLRenderer renderer;
    private final AppDirectory directory;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final LinkedHashMap<String, AppTask> tasks = new LinkedHashMap<>();
    private final ArrayList<Listener> listeners = new ArrayList<>();
    private final HashMap<String, Long> previewTimes = new HashMap<>();
    private boolean released = false;

    public AppTaskManager(XServerDisplayActivity activity, Container container, XServer xServer, WinHandler winHandler,
                          GLRenderer renderer, AppDirectory directory) {
        this.activity = activity;
        this.container = container;
        this.xServer = xServer;
        this.winHandler = winHandler;
        this.renderer = renderer;
        this.directory = directory;
        xServer.windowManager.addOnWindowModificationListener(this);
    }

    public void addListener(Listener listener) {
        if (listener != null && !listeners.contains(listener)) listeners.add(listener);
    }

    public void removeListener(Listener listener) {
        listeners.remove(listener);
    }

    public AppDirectory getDirectory() {
        return directory;
    }

    public AppTask getTask(String taskId) {
        return taskId != null ? tasks.get(taskId) : null;
    }

    public AppTask getTaskByAppId(String appId) {
        if (appId == null) return null;
        for (AppTask task : tasks.values()) {
            if (task.taskId != null && task.app.appId.equals(appId)) return task;
        }
        return null;
    }

    public ArrayList<AppTask> getTasks() {
        return new ArrayList<>(tasks.values());
    }

    public ArrayList<AppTask> getRunningTasks() {
        ArrayList<AppTask> result = new ArrayList<>();
        for (AppTask task : tasks.values()) {
            if (task.state != AppTask.State.STOPPED) result.add(task);
        }
        return result;
    }

    public AppTask getTaskForWindow(int windowId) {
        for (AppTask task : tasks.values()) {
            if (task.containsWindow(windowId)) return task;
        }
        return null;
    }

    public AppTask launch(AppDescriptor app) {
        if (app == null) return null;
        if (app.usesNativePage()) {
            String taskId = "native:" + app.appId;
            AppTask task = tasks.get(taskId);
            if (task != null) {
                task.state = AppTask.State.RUNNING;
                task.lastActiveTime = System.currentTimeMillis();
                directory.recordRecent(app.appId);
                notifyTaskUpdated(task);
                return task;
            }
            task = new AppTask(taskId, app, AppDescriptor.Presentation.NATIVE);
            tasks.put(taskId, task);
            directory.recordRecent(app.appId);
            notifyTaskAdded(task);
            return task;
        }

        if (!app.hasExecutable()) return null;
        AppTask existing = getTaskByAppId(app.appId);
        if (existing != null && !existing.nativeTask) {
            existing.lastActiveTime = System.currentTimeMillis();
            directory.recordRecent(app.appId);
            notifyTaskUpdated(existing);
            return existing;
        }

        String taskId = "wine:" + app.appId;
        final AppTask task = new AppTask(taskId, app, AppDescriptor.Presentation.WINE_WINDOW);
        tasks.put(taskId, task);
        directory.recordRecent(app.appId);
        notifyTaskAdded(task);

        if (winHandler != null) {
            if (app.executable.toLowerCase(Locale.ROOT).endsWith(".lnk")) {
                String args = "\"" + app.executable + "\"";
                if (!app.arguments.isEmpty()) args += " " + app.arguments;
                winHandler.exec("C:\\windows\\system32\\start.exe", args);
            }
            else {
                winHandler.exec(app.executable, app.arguments.isEmpty() ? null : app.arguments);
            }
        }

        mainHandler.postDelayed(() -> {
            if (!tasks.containsValue(task) || task.hasWindows() || task.state != AppTask.State.STARTING) return;
            tasks.remove(task.taskId);
            task.state = AppTask.State.STOPPED;
            notifyTaskRemoved(task);
        }, LAUNCH_TIMEOUT_MS);

        return task;
    }

    public void stopTask(AppTask task) {
        if (task == null) return;
        task.state = AppTask.State.STOPPED;
        tasks.remove(task.taskId);
        if (task.nativeTask) {
            notifyTaskRemoved(task);
            return;
        }
        if (winHandler != null) {
            if (task.processId > 0) {
                winHandler.killProcess(null, task.processId);
            }
            else {
                for (int id : task.getWindowIds()) {
                    Window window = windowById(id);
                    if (window != null && !window.getClassName().isEmpty()) {
                        winHandler.killProcess(window.getClassName(), task.processId);
                        break;
                    }
                }
                if (task.app.hasExecutable()) winHandler.killProcess(task.app.getExecutableName(), 0);
            }
        }
        notifyTaskRemoved(task);
    }

    public void bringTaskToFront(AppTask task) {
        if (task == null || task.nativeTask || winHandler == null) return;
        for (int id : task.getWindowIds()) {
            Window window = windowById(id);
            if (window == null) continue;
            if (!window.attributes.isMapped()) winHandler.showWindow(window.getHandle(), (byte) 1);
            winHandler.bringToFront(window.getClassName(), window.getHandle());
        }
    }

    public boolean requestPreview(AppTask task) {
        if (task == null || task.nativeTask) return false;
        int windowId = task.getPrimaryWindowId();
        if (windowId < 0) return false;
        long now = System.currentTimeMillis();
        Long last = previewTimes.get(task.taskId);
        if (last != null && now - last < PREVIEW_INTERVAL_MS) return false;
        Window window = windowById(windowId);
        if (window == null || window.getContent() == null) return false;
        previewTimes.put(task.taskId, now);
        setTaskPreview(task, window.getContent());
        return true;
    }

    private void setTaskPreview(final AppTask task, Drawable drawable) {
        if (drawable == null || renderer == null) return;
        renderer.takeWindowScreenshot(drawable, (bitmap) -> mainHandler.post(() -> {
            task.preview = scalePreview(bitmap);
            notifyTaskPreview(task);
        }));
    }

    public void setNativePreview(AppTask task, Bitmap bitmap) {
        if (task == null || bitmap == null) return;
        task.preview = scalePreview(bitmap);
        notifyTaskPreview(task);
    }

    private static Bitmap scalePreview(Bitmap bitmap) {
        if (bitmap == null) return null;
        int[] size = ImageUtils.getScaledSize(bitmap.getWidth(), bitmap.getHeight(), 0, 320);
        if (size[0] <= 0 || size[1] <= 0) return bitmap;
        if (size[0] == bitmap.getWidth() && size[1] == bitmap.getHeight()) return bitmap;
        return Bitmap.createScaledBitmap(bitmap, size[0], size[1], true);
    }

    private Window windowById(int id) {
        try (XLock lock = xServer.lock(XServer.Lockable.WINDOW_MANAGER)) {
            return xServer.windowManager.getWindow(id);
        }
    }

    // ---------- WindowManager 回调（XServer 线程） ----------

    @Override
    public void onMapWindow(Window window) {
        if (!isTopLevelAppWindow(window)) return;
        snapshotAndPost(window, true);
    }

    @Override
    public void onUnmapWindow(Window window) {
        if (!isTopLevelAppWindow(window)) return;
        snapshotAndPost(window, false);
    }

    @Override
    public void onDestroyWindow(Window window) {
        final int id = window.id;
        mainHandler.post(() -> handleWindowDestroyed(id));
    }

    @Override
    public void onUpdateWindowGeometry(Window window, boolean resized) {
        final int id = window.id;
        mainHandler.post(() -> {
            AppTask task = getTaskForWindow(id);
            if (task != null) notifyTaskWindowsChanged(task, true);
        });
    }

    @Override
    public void onUpdateWindowContent(Window window) {
        final int id = window.id;
        mainHandler.post(() -> {
            AppTask task = getTaskForWindow(id);
            if (task != null) requestPreview(task);
        });
    }

    private void snapshotAndPost(Window window, boolean mapped) {
        final int id = window.id;
        final String className = window.getClassName();
        final String title = window.getName();
        final int pid = window.getProcessId();
        final int transientFor = window.getTransientFor();
        final Bitmap icon = xServer.pixmapManager.getWindowIcon(window);
        mainHandler.post(() -> {
            if (mapped) attachWindow(id, className, title, pid, transientFor, icon);
            else handleWindowUnmapped(id);
        });
    }

    private boolean isTopLevelAppWindow(Window window) {
        if (window == null || window == xServer.windowManager.rootWindow || window.isWineShellWindow()) return false;
        Window parent = window.getParent();
        if (parent == null) return false;
        if (parent != xServer.windowManager.rootWindow && !parent.isDesktopWindow()) return false;
        if (!window.isInputOutput()) return false;
        if (window.getName().isEmpty() && window.getClassName().isEmpty() && !window.isSurface()) return false;
        return true;
    }

    // ---------- 主线程任务状态维护 ----------

    private void attachWindow(int windowId, String className, String title, int pid, int transientFor, Bitmap icon) {
        if (released) return;
        AppTask target = null;
        boolean created = false;

        if (transientFor > 0) {
            target = getTaskForWindow(transientFor);
        }
        if (target == null && pid > 0) {
            for (AppTask task : tasks.values()) {
                if (!task.nativeTask && task.processId == pid) {
                    target = task;
                    break;
                }
            }
        }
        if (target == null) {
            for (AppTask task : tasks.values()) {
                if (task.containsWindow(windowId)) {
                    target = task;
                    break;
                }
            }
        }
        if (target == null) {
            target = findPendingTaskForWindow(className, title);
        }
        if (target == null) {
            AppDescriptor app = directory.findByClassName(className);
            if (app != null) {
                target = getTaskByAppId(app.appId);
                if (target == null) {
                    String taskId = "wine:" + app.appId;
                    target = new AppTask(taskId, app, AppDescriptor.Presentation.WINE_WINDOW);
                    tasks.put(taskId, target);
                    created = true;
                }
            }
        }
        if (target == null) {
            AppDescriptor dynamic = createDynamicDescriptor(windowId, className, title, pid);
            String taskId = "wine:" + dynamic.appId + (pid > 0 ? ":" + pid : "");
            target = tasks.get(taskId);
            if (target == null) {
                target = new AppTask(taskId, dynamic, AppDescriptor.Presentation.WINE_WINDOW);
                tasks.put(taskId, target);
                created = true;
            }
        }

        boolean alreadyThere = target.containsTopLevelWindow(windowId);
        target.addWindow(windowId, true);
        if (target.processId == 0 && pid > 0) {
            target.processId = pid;
        }
        if (title != null && !title.isEmpty()) target.title = title;
        else if (target.title == null || target.title.isEmpty()) target.title = className;
        if (icon != null) target.icon = icon;
        target.lastActiveTime = System.currentTimeMillis();

        if (created) notifyTaskAdded(target);
        else {
            notifyTaskUpdated(target);
            if (!alreadyThere) notifyTaskWindowsChanged(target, true);
        }
    }

    private AppTask findPendingTaskForWindow(String className, String title) {
        AppTask best = null;
        for (AppTask task : tasks.values()) {
            if (task.nativeTask || task.hasWindows() && task.state != AppTask.State.BACKGROUND) continue;
            AppDescriptor app = task.app;
            boolean match = app.matchesClassName(className) || app.matchesClassName(basename(className));
            if (!match && title != null && !title.isEmpty() && app.name != null && !app.name.isEmpty()) {
                match = title.toLowerCase(Locale.ROOT).contains(app.name.toLowerCase(Locale.ROOT));
            }
            if (match && (best == null || task.createdAt > best.createdAt)) best = task;
        }
        return best;
    }

    private AppDescriptor createDynamicDescriptor(int windowId, String className, String title, int pid) {
        String key = className != null && !className.isEmpty() ? className.toLowerCase(Locale.ROOT) : "window-" + windowId;
        String name = title != null && !title.isEmpty() ? title : (className != null && !className.isEmpty() ? className : "Window " + windowId);
        return new AppDescriptor("window:" + key, name, AppDescriptor.Kind.DYNAMIC, AppDescriptor.Presentation.WINE_WINDOW,
                R.drawable.taskmgr_process, className != null ? className : "", "", className != null ? className : "", null, "");
    }

    private void handleWindowUnmapped(int windowId) {
        AppTask task = getTaskForWindow(windowId);
        if (task == null) return;
        if (task.containsTopLevelWindow(windowId)) {
            int mapped = 0;
            for (int id : task.getWindowIds()) {
                Window window = windowById(id);
                if (window != null && window.attributes.isMapped()) mapped++;
            }
            if (mapped == 0) {
                task.state = AppTask.State.BACKGROUND;
                notifyTaskUpdated(task);
            }
        }
    }

    private void handleWindowDestroyed(int windowId) {
        if (released) return;
        AppTask task = getTaskForWindow(windowId);
        if (task == null) return;
        boolean wasTopLevel = task.containsTopLevelWindow(windowId);
        task.removeWindow(windowId);
        if (!task.nativeTask && !task.hasWindows()) {
            tasks.remove(task.taskId);
            task.state = AppTask.State.STOPPED;
            notifyTaskRemoved(task);
        }
        else if (wasTopLevel) {
            notifyTaskWindowsChanged(task, true);
            notifyTaskUpdated(task);
        }
    }

    private static String basename(String path) {
        if (path == null) return "";
        String normalized = path.replace('/', '\\');
        int index = normalized.lastIndexOf('\\');
        return index >= 0 ? normalized.substring(index + 1) : normalized;
    }

    private void notifyTaskAdded(AppTask task) {
        for (Listener listener : new ArrayList<>(listeners)) listener.onTaskAdded(task);
    }

    private void notifyTaskUpdated(AppTask task) {
        for (Listener listener : new ArrayList<>(listeners)) listener.onTaskUpdated(task);
    }

    private void notifyTaskRemoved(AppTask task) {
        for (Listener listener : new ArrayList<>(listeners)) listener.onTaskRemoved(task);
    }

    private void notifyTaskWindowsChanged(AppTask task, boolean geometryChanged) {
        for (Listener listener : new ArrayList<>(listeners)) listener.onTaskWindowsChanged(task, geometryChanged);
    }

    private void notifyTaskPreview(AppTask task) {
        for (Listener listener : new ArrayList<>(listeners)) listener.onTaskPreview(task);
    }

    public void release() {
        released = true;
        mainHandler.removeCallbacksAndMessages(null);
        xServer.windowManager.removeOnWindowModificationListener(this);
        listeners.clear();
        tasks.clear();
        previewTimes.clear();
    }
}