package com.winlator.display;

import android.graphics.Color;
import android.view.Gravity;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import com.winlator.R;
import com.winlator.XServerDisplayActivity;
import com.winlator.container.Container;
import com.winlator.container.ContainerManager;
import com.winlator.container.FileInfo;
import com.winlator.core.UnitUtils;
import com.winlator.winhandler.WinHandler;

import java.util.ArrayList;
import java.util.Locale;

/** 原生「文件管理」页面：直接读取容器 drive_c 与配置的盘符目录。 */
public class ContainerFilesPage implements NativeAppPage {
    @Override
    public String getId() {
        return NativeAppRegistry.PAGE_CONTAINER_FILES;
    }

    @Override
    public View createView(XServerDisplayActivity activity, Container container, WinHandler winHandler) {
        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.parseColor("#1b1e21"));
        root.setPadding(dp(activity, 12), dp(activity, 8), dp(activity, 12), dp(activity, 12));

        TextView pathView = new TextView(activity);
        pathView.setTextColor(Color.parseColor("#fafafa"));
        pathView.setTextSize(15);
        pathView.setSingleLine(true);
        root.addView(pathView);

        LinearLayout navRow = new LinearLayout(activity);
        navRow.setOrientation(LinearLayout.HORIZONTAL);
        Button upButton = new Button(activity);
        upButton.setText(R.string.native_files_up);
        navRow.addView(upButton, new LinearLayout.LayoutParams(0, dp(activity, 44), 1.0f));
        Button refreshButton = new Button(activity);
        refreshButton.setText(R.string.native_files_refresh);
        navRow.addView(refreshButton, new LinearLayout.LayoutParams(0, dp(activity, 44), 1.0f));
        root.addView(navRow);

        ListView listView = new ListView(activity);
        listView.setBackgroundColor(Color.parseColor("#14171a"));
        root.addView(listView, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1.0f));

        final ContainerManager[] managerRef = {new ContainerManager(activity)};
        final ArrayList<FileInfo> stack = new ArrayList<>();
        final ArrayList<FileInfo> currentItems = new ArrayList<>();
        final ArrayAdapter<String> adapter = new ArrayAdapter<>(activity, android.R.layout.simple_list_item_1, new ArrayList<String>());
        listView.setAdapter(adapter);

        Runnable refresh = new Runnable() {
            @Override
            public void run() {
                FileInfo parent = stack.isEmpty() ? null : stack.get(stack.size() - 1);
                currentItems.clear();
                currentItems.addAll(managerRef[0].loadFiles(container, parent));
                ArrayList<String> labels = new ArrayList<>();
                for (FileInfo info : currentItems) {
                    String prefix = info.type == FileInfo.Type.FILE ? "  " : "▸ ";
                    String size = info.type == FileInfo.Type.FILE ? String.format(Locale.ENGLISH, "  (%s)", formatSize(info.getSize())) : "";
                    labels.add(prefix + info.getDisplayName() + size);
                }
                adapter.clear();
                adapter.addAll(labels);
                adapter.notifyDataSetChanged();
                if (parent == null) pathView.setText(R.string.native_files_root);
                else pathView.setText(parent.name + "  ·  " + parent.path);
                upButton.setEnabled(!stack.isEmpty());
            }
        };

        listView.setOnItemClickListener((parent, view, position, id) -> {
            if (position < 0 || position >= currentItems.size()) return;
            FileInfo info = currentItems.get(position);
            if (info.type == FileInfo.Type.FILE) return;
            stack.add(info);
            refresh.run();
        });
        upButton.setOnClickListener(v -> {
            if (!stack.isEmpty()) {
                stack.remove(stack.size() - 1);
                refresh.run();
            }
        });
        refreshButton.setOnClickListener(v -> {
            managerRef[0] = new ContainerManager(activity);
            refresh.run();
        });

        refresh.run();
        return root;
    }

    private static int dp(XServerDisplayActivity activity, int value) {
        return (int)UnitUtils.dpToPx(value);
    }

    private static String formatSize(long bytes) {
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024 * 1024) return String.format(Locale.ENGLISH, "%.1f KB", bytes / 1024.0f);
        return String.format(Locale.ENGLISH, "%.1f MB", bytes / (1024.0f * 1024.0f));
    }
}