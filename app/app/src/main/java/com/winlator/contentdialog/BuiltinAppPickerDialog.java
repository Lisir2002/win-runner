package com.winlator.contentdialog;

import android.content.Context;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.ListView;
import android.widget.TextView;

import com.winlator.R;
import com.winlator.container.Container;
import com.winlator.core.BuiltinAppManager;
import com.winlator.core.ModuleManager;

import java.util.ArrayList;

/**
 * 容器创建页 / 设置页的「内置应用」选择器。
 * 只列出模块市场里已经下载的应用，支持全选/全不选，标出已内置版本与可更新状态。
 */
public class BuiltinAppPickerDialog extends ContentDialog {
    public interface OnConfirmListener {
        void onConfirm(ArrayList<String> selectedIds, boolean reinjectUpdates);
    }

    private final Context context;
    private final Container container;
    private final ArrayList<String> selectedIds;
    private final OnConfirmListener listener;
    private final ArrayList<ModuleManager.Module> apps = new ArrayList<>();
    private final ListView listView;
    private final CheckBox cbReinjectUpdates;
    private ArrayAdapter<String> adapter;

    public BuiltinAppPickerDialog(Context context, Container container, ArrayList<String> selectedIds, OnConfirmListener listener) {
        super(context, R.layout.builtin_app_picker_dialog);
        this.context = context;
        this.container = container;
        this.selectedIds = selectedIds != null ? new ArrayList<>(selectedIds) : new ArrayList<>();
        this.listener = listener;

        setTitle(R.string.builtin_apps_picker_title);

        listView = findViewById(R.id.LVApps);
        TextView emptyView = findViewById(R.id.TVEmpty);
        cbReinjectUpdates = findViewById(R.id.CBReinjectUpdates);
        Button btSelectAll = findViewById(R.id.BSelectAll);
        Button btSelectNone = findViewById(R.id.BDeselectAll);

        apps.addAll(BuiltinAppManager.getDownloadedAppModules(context));

        if (apps.isEmpty()) {
            listView.setVisibility(View.GONE);
            emptyView.setVisibility(View.VISIBLE);
            btSelectAll.setEnabled(false);
            btSelectNone.setEnabled(false);
            cbReinjectUpdates.setVisibility(View.GONE);
        }
        else {
            emptyView.setVisibility(View.GONE);
            listView.setVisibility(View.VISIBLE);
            String[] items = new String[apps.size()];
            for (int i = 0; i < apps.size(); i++) items[i] = buildItemText(apps.get(i));
            adapter = new ArrayAdapter<>(context, R.layout.builtin_app_list_item, items);
            listView.setChoiceMode(ListView.CHOICE_MODE_MULTIPLE);
            listView.setAdapter(adapter);
            for (int i = 0; i < apps.size(); i++) {
                if (this.selectedIds.contains(apps.get(i).id)) listView.setItemChecked(i, true);
            }

            listView.setOnItemClickListener((parent, view, position, id) -> updateReinjectCheckBox());

            btSelectAll.setOnClickListener((v) -> {
                for (int i = 0; i < apps.size(); i++) listView.setItemChecked(i, true);
                refreshList();
            });
            btSelectNone.setOnClickListener((v) -> {
                listView.clearChoices();
                refreshList();
            });
            updateReinjectCheckBox();
        }

        setOnConfirmCallback(() -> {
            ArrayList<String> result = new ArrayList<>();
            for (int i = 0; i < apps.size(); i++) {
                if (listView.isItemChecked(i)) result.add(apps.get(i).id);
            }
            boolean reinjectUpdates = cbReinjectUpdates.getVisibility() == View.VISIBLE && cbReinjectUpdates.isChecked();
            if (listener != null) listener.onConfirm(result, reinjectUpdates);
        });
    }

    private void refreshList() {
        if (adapter != null) adapter.notifyDataSetChanged();
        listView.invalidateViews();
        updateReinjectCheckBox();
    }

    private String buildItemText(ModuleManager.Module module) {
        String installedVersion = ModuleManager.getInstalledVersion(context, module.id);
        if (installedVersion == null || installedVersion.isEmpty()) installedVersion = module.version;
        StringBuilder builder = new StringBuilder();
        builder.append(module.name).append("  v").append(installedVersion);
        if (module.size > 0) builder.append("  ·  ").append(ModuleManager.formatSize(module.size));
        builder.append('\n');

        if (module.isInstaller()) {
            builder.append(context.getString(R.string.builtin_apps_status_installer)).append('\n');
        }

        if (container != null) {
            String appliedVersion = BuiltinAppManager.getAppliedVersion(container, module.id);
            if (appliedVersion.isEmpty()) {
                builder.append(context.getString(R.string.builtin_apps_status_not_applied));
            }
            else if (appliedVersion.equals(installedVersion)) {
                builder.append(context.getString(R.string.builtin_apps_status_applied, appliedVersion));
            }
            else {
                builder.append(context.getString(R.string.builtin_apps_status_update, appliedVersion, installedVersion));
            }
        }
        else {
            builder.append(context.getString(R.string.builtin_apps_status_not_applied));
        }
        return builder.toString();
    }

    private void updateReinjectCheckBox() {
        if (container == null || apps.isEmpty()) {
            cbReinjectUpdates.setVisibility(View.GONE);
            return;
        }
        int updates = 0;
        for (int i = 0; i < apps.size(); i++) {
            if (!listView.isItemChecked(i)) continue;
            ModuleManager.Module module = apps.get(i);
            String appliedVersion = BuiltinAppManager.getAppliedVersion(container, module.id);
            if (appliedVersion.isEmpty()) continue;
            String installedVersion = ModuleManager.getInstalledVersion(context, module.id);
            if (installedVersion != null && !installedVersion.isEmpty() && !appliedVersion.equals(installedVersion)) updates++;
        }
        if (updates > 0) {
            boolean wasVisible = cbReinjectUpdates.getVisibility() == View.VISIBLE;
            cbReinjectUpdates.setVisibility(View.VISIBLE);
            if (!wasVisible) cbReinjectUpdates.setChecked(true);
            cbReinjectUpdates.setText(context.getString(R.string.builtin_apps_reinject_updates, updates));
        }
        else {
            cbReinjectUpdates.setVisibility(View.GONE);
            cbReinjectUpdates.setChecked(false);
        }
    }
}