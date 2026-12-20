package com.winlator;

import android.app.Activity;
import android.content.Context;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.winlator.contentdialog.ContentDialog;
import com.winlator.core.AppUtils;
import com.winlator.core.FileUtils;
import com.winlator.core.ModuleManager;
import com.winlator.xenvironment.RootFSInstaller;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;

/**
 * 模块市场：展示运行时、组件、GPU 驱动三类可拆卸模块，支持从 GitHub 下载、校验安装与卸载。
 */
public class ModuleMarketFragment extends Fragment {
    private RecyclerView recyclerView;
    private TextView summaryView;
    private TextView hintView;
    private ProgressBar loadingBar;
    private Button refreshButton;
    private ModuleAdapter adapter;
    private final ArrayList<ModuleManager.Module> catalogModules = new ArrayList<>();
    private boolean loading;
    private boolean autoInstallRequired;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.module_market_fragment, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        if (getActivity() instanceof AppCompatActivity) {
            ((AppCompatActivity)getActivity()).getSupportActionBar().setTitle(R.string.module_market);
        }

        recyclerView = view.findViewById(R.id.RecyclerView);
        summaryView = view.findViewById(R.id.TVMarketSummary);
        hintView = view.findViewById(R.id.TVMarketHint);
        loadingBar = view.findViewById(R.id.PBLoading);
        refreshButton = view.findViewById(R.id.BTRefresh);

        recyclerView.setLayoutManager(new LinearLayoutManager(getContext()));
        adapter = new ModuleAdapter();
        recyclerView.setAdapter(adapter);

        refreshButton.setOnClickListener((v) -> refreshCatalog(true));
        autoInstallRequired = getArguments() != null && getArguments().getBoolean("auto_install_required", false);

        setCatalog(ModuleManager.getCatalog(requireContext()));
        adapter.startRequiredDownloads();
        refreshCatalog(false);
    }

    @Override
    public void onResume() {
        super.onResume();
        if (adapter != null) {
            adapter.notifyDataSetChanged();
            updateSummary();
        }
    }

    private void setCatalog(List<ModuleManager.Module> modules) {
        catalogModules.clear();
        catalogModules.addAll(modules);
        if (adapter != null) adapter.setModules(modules);
        updateSummary();
    }

    private void refreshCatalog(boolean manual) {
        if (loading) return;
        loading = true;
        loadingBar.setVisibility(View.VISIBLE);
        refreshButton.setEnabled(false);
        Context appContext = requireContext().getApplicationContext();
        ModuleManager.refreshCatalog(appContext, (modules, fromNetwork, error) -> {
            if (!isAdded()) return;
            loading = false;
            loadingBar.setVisibility(View.GONE);
            refreshButton.setEnabled(true);
            if (fromNetwork) {
                hintView.setText(R.string.module_market_hint);
                setCatalog(modules);
                adapter.startRequiredDownloads();
            }
            else {
                hintView.setText(R.string.module_market_offline_hint);
                if (catalogModules.isEmpty() && modules != null && !modules.isEmpty()) setCatalog(modules);
                else updateSummary();
                if (manual) {
                    AppUtils.showToast(requireContext(), getString(R.string.module_catalog_refresh_failed, error != null ? error : ""));
                }
            }
        });
    }

    private void updateSummary() {
        if (summaryView == null) return;
        Context context = getContext();
        if (context == null) return;
        int installedCount = 0;
        for (ModuleManager.Module module : catalogModules) {
            if (ModuleManager.isInstalled(context, module.id)) installedCount++;
        }
        String used = ModuleManager.formatSize(ModuleManager.getInstalledTotalBytes(context));
        summaryView.setText(getString(R.string.module_market_summary, installedCount, catalogModules.size(), used));
    }

    private String categoryTitle(String category) {
        switch (category) {
            case ModuleManager.CATEGORY_RUNTIME:
                return getString(R.string.module_category_runtime);
            case ModuleManager.CATEGORY_COMPONENT:
                return getString(R.string.module_category_component);
            case ModuleManager.CATEGORY_DRIVER:
                return getString(R.string.module_category_driver);
            default:
                return category;
        }
    }

    private class ModuleAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
        private static final int TYPE_HEADER = 0;
        private static final int TYPE_MODULE = 1;
        private final ArrayList<ModuleManager.Module> modules = new ArrayList<>();
        private final ArrayList<Object> rows = new ArrayList<>();
        private final HashMap<String, Integer> progressMap = new HashMap<>();
        private final HashSet<String> downloadingIds = new HashSet<>();

        public void setModules(List<ModuleManager.Module> list) {
            modules.clear();
            modules.addAll(list);
            rebuildRows();
            notifyDataSetChanged();
        }

        private void rebuildRows() {
            rows.clear();
            List<String> order = ModuleManager.getCategoryOrder();
            for (String category : order) {
                boolean headerAdded = false;
                for (ModuleManager.Module module : modules) {
                    if (!category.equals(module.category)) continue;
                    if (!headerAdded) {
                        rows.add(categoryTitle(category));
                        headerAdded = true;
                    }
                    rows.add(module);
                }
            }
        }

        @Override
        public int getItemViewType(int position) {
            return rows.get(position) instanceof String ? TYPE_HEADER : TYPE_MODULE;
        }

        @Override
        public int getItemCount() {
            return rows.size();
        }

        @NonNull
        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            LayoutInflater inflater = LayoutInflater.from(parent.getContext());
            if (viewType == TYPE_HEADER) {
                return new HeaderHolder(inflater.inflate(R.layout.module_market_header, parent, false));
            }
            return new ModuleHolder(inflater.inflate(R.layout.module_market_item, parent, false));
        }

        @Override
        public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
            Object row = rows.get(position);
            if (row instanceof String) {
                ((HeaderHolder)holder).title.setText((String)row);
            }
            else {
                bindModule((ModuleHolder)holder, (ModuleManager.Module)row);
            }
        }

        private void bindModule(ModuleHolder holder, ModuleManager.Module module) {
            Context context = holder.itemView.getContext();
            holder.name.setText(module.name);
            holder.required.setVisibility(module.required ? View.VISIBLE : View.GONE);
            holder.description.setText(module.description);

            boolean installed = ModuleManager.isInstalled(context, module.id);
            String installedVersion = ModuleManager.getInstalledVersion(context, module.id);
            String status = installed ? getString(R.string.module_status_installed, installedVersion != null ? installedVersion : "") : getString(R.string.module_status_not_installed);
            holder.meta.setText(getString(R.string.module_meta_format, module.version, ModuleManager.formatSize(module.size), status));

            boolean isDownloading = downloadingIds.contains(module.id);
            if (isDownloading) {
                int percent = progressMap.containsKey(module.id) ? progressMap.get(module.id) : 0;
                holder.actionButton.setEnabled(false);
                holder.actionButton.setText(R.string.module_downloading);
                holder.progressLayout.setVisibility(View.VISIBLE);
                holder.progressBar.setProgress(percent);
                holder.progressText.setText(getString(R.string.module_progress_format, percent));
            }
            else {
                holder.progressLayout.setVisibility(View.GONE);
                holder.actionButton.setEnabled(true);
                if (installed) {
                    boolean hasUpdate = module.version != null && !module.version.equals(installedVersion);
                    holder.actionButton.setText(hasUpdate ? R.string.module_update : R.string.module_uninstall);
                    holder.actionButton.setOnClickListener((v) -> confirmRemove(module, installedVersion));
                }
                else {
                    holder.actionButton.setText(R.string.module_download);
                    holder.actionButton.setOnClickListener((v) -> startDownload(module));
                }
            }
        }

        private void startRequiredDownloads() {
            if (!isAdded() || !autoInstallRequired) return;
            ArrayList<ModuleManager.Module> missing = ModuleManager.getMissingRequiredModules(requireContext());
            for (ModuleManager.Module module : missing) {
                if (!downloadingIds.contains(module.id)) startDownload(module);
            }
        }

        private int findPosition(ModuleManager.Module module) {
            for (int i = 0; i < rows.size(); i++) {
                if (rows.get(i) == module) return i;
            }
            return -1;
        }

        private void startDownload(final ModuleManager.Module module) {
            if (downloadingIds.contains(module.id)) return;
            downloadingIds.add(module.id);
            progressMap.put(module.id, 0);
            int position = findPosition(module);
            if (position >= 0) notifyItemChanged(position);

            Context appContext = requireContext().getApplicationContext();
            ModuleManager.downloadModule(appContext, module, new ModuleManager.DownloadCallback() {
                @Override
                public void onProgress(int percent) {
                    progressMap.put(module.id, percent);
                    int pos = findPosition(module);
                    if (pos >= 0) notifyItemChanged(pos);
                }

                @Override
                public void onComplete(boolean success, String error) {
                    downloadingIds.remove(module.id);
                    progressMap.remove(module.id);
                    int pos = findPosition(module);
                    if (pos >= 0) notifyItemChanged(pos);
                    if (!isAdded()) return;
                    updateSummary();
                    Context context = getContext();
                    if (context == null) return;
                    if (success) {
                        AppUtils.showToast(context, getString(R.string.module_download_success, module.name));
                        if ("runtime-rootfs".equals(module.id) && getActivity() instanceof MainActivity) {
                            RootFSInstaller.installIfNeeded((MainActivity)getActivity());
                        }
                    }
                    else {
                        AppUtils.showToast(context, getString(R.string.module_download_failed, error != null ? error : ""));
                    }
                }
            });
        }

        private void confirmRemove(final ModuleManager.Module module, final String installedVersion) {
            if (!isAdded()) return;
            ContentDialog.confirm(requireContext(), R.string.module_remove_confirm, () -> {
                Context context = getContext();
                if (context == null) return;
                boolean removed = ModuleManager.removeModule(context, module.id);
                if (removed) {
                    if ("runtime-rootfs".equals(module.id)) {
                        File rootDir = new File(context.getFilesDir(), "rootfs");
                        if (rootDir.exists()) FileUtils.delete(rootDir);
                    }
                    else if ("runtime-pulseaudio".equals(module.id)) {
                        File pulseDir = new File(context.getFilesDir(), "pulseaudio");
                        if (pulseDir.exists()) FileUtils.delete(pulseDir);
                    }
                    AppUtils.showToast(context, getString(R.string.module_remove_success, module.name));
                }
                else {
                    AppUtils.showToast(context, getString(R.string.module_remove_failed, module.name));
                }
                notifyDataSetChanged();
                updateSummary();
            });
        }

        private class HeaderHolder extends RecyclerView.ViewHolder {
            private final TextView title;

            private HeaderHolder(View view) {
                super(view);
                title = view.findViewById(R.id.TVHeader);
            }
        }

        private class ModuleHolder extends RecyclerView.ViewHolder {
            private final TextView name;
            private final TextView required;
            private final TextView meta;
            private final TextView description;
            private final Button actionButton;
            private final LinearLayout progressLayout;
            private final ProgressBar progressBar;
            private final TextView progressText;

            private ModuleHolder(View view) {
                super(view);
                name = view.findViewById(R.id.TVName);
                required = view.findViewById(R.id.TVRequired);
                meta = view.findViewById(R.id.TVMeta);
                description = view.findViewById(R.id.TVDescription);
                actionButton = view.findViewById(R.id.BTAction);
                progressLayout = view.findViewById(R.id.LLProgress);
                progressBar = view.findViewById(R.id.PBProgress);
                progressText = view.findViewById(R.id.TVProgress);
            }
        }
    }
}
