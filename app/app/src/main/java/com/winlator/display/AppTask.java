package com.winlator.display;

import android.graphics.Bitmap;
import android.graphics.Rect;

import com.winlator.xserver.Window;
import com.winlator.xserver.XLock;
import com.winlator.xserver.XServer;

import java.util.ArrayList;
import java.util.List;

/**
 * 任务模型：应用目录中的一个应用在会话中的一次运行实例。
 * 记录启动状态、关联的 X11 顶层窗口、呈现方式、标题图标以及预览快照。
 */
public class AppTask {
    public enum State { STARTING, RUNNING, BACKGROUND, STOPPED }

    public final String taskId;
    public final AppDescriptor app;
    public final long createdAt;
    public final AppDescriptor.Presentation presentation;
    public State state;
    public int processId;
    public String title;
    public Bitmap icon;
    public Bitmap preview;
    public long lastActiveTime;
    public boolean nativeTask;
    public boolean minimized;

    private final ArrayList<Integer> windowIds = new ArrayList<>();
    private final ArrayList<Integer> allWindowIds = new ArrayList<>();

    public AppTask(String taskId, AppDescriptor app, AppDescriptor.Presentation presentation) {
        this.taskId = taskId;
        this.app = app;
        this.presentation = presentation;
        this.nativeTask = presentation == AppDescriptor.Presentation.NATIVE;
        this.createdAt = System.currentTimeMillis();
        this.lastActiveTime = createdAt;
        this.title = app.name;
        this.state = nativeTask ? State.RUNNING : State.STARTING;
    }

    public List<Integer> getWindowIds() {
        return new ArrayList<>(windowIds);
    }

    public List<Integer> getAllWindowIds() {
        return new ArrayList<>(allWindowIds);
    }

    public void addWindow(int windowId, boolean topLevel) {
        if (topLevel && !windowIds.contains(windowId)) windowIds.add(windowId);
        if (!allWindowIds.contains(windowId)) allWindowIds.add(windowId);
        if (topLevel) state = State.RUNNING;
        lastActiveTime = System.currentTimeMillis();
    }

    public void removeWindow(int windowId) {
        windowIds.remove(Integer.valueOf(windowId));
        allWindowIds.remove(Integer.valueOf(windowId));
    }

    public boolean containsWindow(int windowId) {
        return windowIds.contains(windowId) || allWindowIds.contains(windowId);
    }

    public boolean containsTopLevelWindow(int windowId) {
        return windowIds.contains(windowId);
    }

    public boolean usesNativePage() {
        return presentation == AppDescriptor.Presentation.NATIVE && app.isNativePageAvailable();
    }

    public boolean hasWindows() {
        return !windowIds.isEmpty();
    }

    public int getPrimaryWindowId() {
        return windowIds.isEmpty() ? -1 : windowIds.get(windowIds.size() - 1);
    }

    /** 计算任务所有顶层窗口在虚拟桌面上的并集区域。 */
    public Rect computeVirtualBounds(XServer xServer) {
        if (windowIds.isEmpty() || xServer == null) return null;
        int left = Integer.MAX_VALUE;
        int top = Integer.MAX_VALUE;
        int right = Integer.MIN_VALUE;
        int bottom = Integer.MIN_VALUE;
        try (XLock lock = xServer.lock(XServer.Lockable.WINDOW_MANAGER)) {
            for (int id : windowIds) {
                Window window = xServer.windowManager.getWindow(id);
                if (window == null || window.getWidth() <= 0 || window.getHeight() <= 0) continue;
                int x = window.getRootX();
                int y = window.getRootY();
                left = Math.min(left, x);
                top = Math.min(top, y);
                right = Math.max(right, x + window.getWidth());
                bottom = Math.max(bottom, y + window.getHeight());
            }
        }
        if (left == Integer.MAX_VALUE) return null;
        return new Rect(left, top, right, bottom);
    }
}