package com.winlator.display;

import android.graphics.Color;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.winlator.R;
import com.winlator.XServerDisplayActivity;
import com.winlator.container.Container;
import com.winlator.core.BuiltinAppManager;
import com.winlator.core.ModuleManager;
import com.winlator.core.UnitUtils;
import com.winlator.winhandler.OnGetProcessInfoListener;
import com.winlator.winhandler.ProcessInfo;
import com.winlator.winhandler.WinHandler;
import com.winlator.xenvironment.RootFS;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/** 原生「系统信息」页面：直接读取容器配置、已内置应用与 Wine 进程列表。 */
public class ContainerInfoPage implements NativeAppPage {
    @Override
    public String getId() {
        return NativeAppRegistry.PAGE_CONTAINER_INFO;
    }

    @Override
    public View createView(XServerDisplayActivity activity, Container container, WinHandler winHandler) {
        ScrollView scrollView = new ScrollView(activity);
        scrollView.setBackgroundColor(Color.parseColor("#1b1e21"));

        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = (int)UnitUtils.dpToPx(14);
        root.setPadding(pad, pad, pad, pad);
        scrollView.addView(root, new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView infoView = new TextView(activity);
        infoView.setTextColor(Color.parseColor("#e0e0e0"));
        infoView.setTextSize(15);
        infoView.setLineSpacing(0, 1.15f);
        root.addView(infoView, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        Button refreshButton = new Button(activity);
        refreshButton.setText(R.string.native_info_refresh_processes);
        LinearLayout.LayoutParams buttonParams = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (int)UnitUtils.dpToPx(46));
        buttonParams.topMargin = pad / 2;
        root.addView(refreshButton, buttonParams);

        TextView processView = new TextView(activity);
        processView.setTextColor(Color.parseColor("#b0bec5"));
        processView.setTextSize(14);
        processView.setLineSpacing(0, 1.1f);
        root.addView(processView, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        final StringBuilder summary = new StringBuilder();
        summary.append(activity.getString(R.string.native_info_name)).append(": ").append(container.getName()).append('\n');
        summary.append(activity.getString(R.string.native_info_screen)).append(": ").append(container.getScreenSize()).append('\n');
        summary.append(activity.getString(R.string.native_info_wine)).append(": ").append(container.getWineVersion()).append('\n');
        summary.append(activity.getString(R.string.native_info_box64)).append(": ").append(container.getBox64Preset()).append('\n');
        summary.append(activity.getString(R.string.native_info_graphics)).append(": ").append(container.getGraphicsDriver()).append('\n');
        summary.append(activity.getString(R.string.native_info_dxwrapper)).append(": ").append(container.getDXWrapper()).append('\n');
        summary.append(activity.getString(R.string.native_info_display_mode)).append(": ")
                .append(container.getDisplayMode() == DisplayMode.DESKTOP ? activity.getString(R.string.display_mode_desktop) : activity.getString(R.string.display_mode_mobile)).append('\n');
        summary.append(activity.getString(R.string.native_info_root)).append(": ").append(container.getRootDir().getPath()).append('\n');
        RootFS rootFS = RootFS.find(activity);
        if (rootFS != null && rootFS.getRootDir() != null) {
            summary.append(activity.getString(R.string.native_info_rootfs)).append(": ").append(rootFS.getRootDir().getPath()).append('\n');
        }

        ArrayList<String> selected = BuiltinAppManager.getSelectedIds(container);
        summary.append(activity.getString(R.string.native_info_builtin)).append(": ");
        if (selected.isEmpty()) {
            summary.append(activity.getString(R.string.native_info_none));
        }
        else {
            StringBuilder names = new StringBuilder();
            for (String id : selected) {
                ModuleManager.Module module = ModuleManager.findModule(activity, id);
                if (names.length() > 0) names.append("、");
                names.append(module != null ? module.name : id);
            }
            summary.append(names);
        }
        summary.append('\n');
        summary.append(activity.getString(R.string.native_info_desktop_shortcuts)).append(": ").append(countDesktopShortcuts(container));
        infoView.setText(summary.toString());

        final boolean[] detached = {false};
        final OnGetProcessInfoListener[] listenerRef = {null};
        final Map<Integer, ProcessInfo> processes = new LinkedHashMap<>();
        scrollView.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override
            public void onViewAttachedToWindow(View v) {}

            @Override
            public void onViewDetachedFromWindow(View v) {
                detached[0] = true;
                if (listenerRef[0] != null && winHandler != null) {
                    winHandler.setOnGetProcessInfoListener(null);
                    listenerRef[0] = null;
                }
            }
        });

        refreshButton.setOnClickListener(v -> {
            if (winHandler == null) return;
            processes.clear();
            processView.setText(R.string.native_info_loading_processes);
            OnGetProcessInfoListener listener = new OnGetProcessInfoListener() {
                @Override
                public void onGetProcessInfo(int index, int count, ProcessInfo processInfo) {
                    if (processInfo != null) processes.put(processInfo.pid, processInfo);
                    if (detached[0]) return;
                    final int total = count;
                    final int current = index + 1;
                    if (current >= total || total <= 0) {
                        activity.runOnUiThread(() -> {
                            if (detached[0]) return;
                            StringBuilder builder = new StringBuilder();
                            builder.append(activity.getString(R.string.native_info_processes)).append(": ").append(processes.size()).append('\n');
                            for (ProcessInfo info : processes.values()) {
                                builder.append("• ").append(info.name).append("  (PID ").append(info.pid).append(", ")
                                        .append(info.getFormattedMemoryUsage()).append(")\n");
                            }
                            processView.setText(builder.toString());
                        });
                        if (winHandler.getOnGetProcessInfoListener() == listenerRef[0]) {
                            winHandler.setOnGetProcessInfoListener(null);
                            listenerRef[0] = null;
                        }
                    }
                    else {
                        activity.runOnUiThread(() -> {
                            if (!detached[0]) processView.setText(String.format(Locale.ENGLISH, "%s %d / %d", activity.getString(R.string.native_info_loading_processes), current, total));
                        });
                    }
                }
            };
            listenerRef[0] = listener;
            winHandler.setOnGetProcessInfoListener(listener);
            winHandler.listProcesses();
        });

        return scrollView;
    }

    private static int countDesktopShortcuts(Container container) {
        int count = 0;
        try {
            java.io.File desktopDir = new java.io.File(container.getUserDir(), "Desktop");
            java.io.File[] files = desktopDir.listFiles();
            if (files != null) {
                for (java.io.File file : files) {
                    if (file.isFile() && (file.getName().endsWith(".desktop") || file.getName().endsWith(".lnk") || file.getName().endsWith(".exe"))) count++;
                }
            }
        }
        catch (Exception ignored) {}
        return count;
    }
}