package com.winlator;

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

import com.google.android.material.tabs.TabLayout;
import com.winlator.contentdialog.ContentDialog;
import com.winlator.core.AppUtils;
import com.winlator.core.BuiltinAppManager;
import com.winlator.core.FileUtils;
import com.winlator.core.ModuleManager;
import com.winlator.xenvironment.RootFSInstaller;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

/**
 * 模块市场：展示运行时、组件、GPU 驱动等可拆卸模块，支持下载队列、暂停/继续/取消/优先与卸载。
 * 模块清单、分类与排序全部由远程索引动态驱动；内置「全部 / 已安装」两个页签。
 */
public class ModuleMarketFragment extends Fragment {
    private RecyclerView recyclerView;
    private TextView summaryView;
    private TextView hintView;
    private TextView emptyView;
    private ProgressBar loadingBar;
    private Button refreshButton;
    private Button concurrencyButton;
    private Button updateAllButton;
    private TabLayout tabLayout;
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
        emptyView = view.findViewById(R.id.TVMarketEmpty);
        loadingBar = view.findViewById(R.id.PBLoading);
        refreshButton = view.findViewById(R.id.BTRefresh);
        concurrencyButton = view.findViewById(R.id.BTConcurrency);
        updateAllButton = view.findViewById(R.id.BTUpdateAll);
        tabLayout = view.findViewById(R.id.TabLayout);

        recyclerView.setLayoutManager(new LinearLayoutManager(getContext()));
        adapter = new ModuleAdapter();
        recyclerView.setAdapter(adapter);

        refreshButton.setOnClickListener((v) -> refreshCatalog(true));
        concurrencyButton.setOnClickListener((v) -> showConcurrencyDialog());
        updateAllButton.setOnClickListener((v) -> adapter.enqueueAllUpdates());
        tabLayout.addOnTabSelectedListener(new TabLayout.OnTabSelectedListener() {
            @Override
            public void onTabSelected(TabLayout.Tab tab) {
                adapter.switchTab(tab.getPosition());
            }

            @Override
            public void onTabUnselected(TabLayout.Tab tab) {}

            @Override
            public void onTabReselected(TabLayout.Tab tab) {}
        });
        refreshConcurrencyButton();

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
            refreshConcurrencyButton();
        }
    }

    private void refreshConcurrencyButton() {
        if (concurrencyButton == null || getContext() == null) return;
        concurrencyButton.setText(getString(R.string.module_concurrency_button, ModuleManager.getConcurrency(getContext())));
    }

    private void showConcurrencyDialog() {
        if (getContext() == null) return;
        String[] items = {"1", "2", "3", "4", "5"};
        ContentDialog.showSelectionList(getContext(), R.string.module_concurrency_title, items, false, (positions) -> {
            if (positions != null && !positions.isEmpty()) {
                ModuleManager.setConcurrency(requireContext(), Integer.parseInt(items[positions.get(0)]));
                refreshConcurrencyButton();
                adapter.notifyDataSetChanged();
            }
        });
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
        if (summaryView == null || getContext() == null) return;
        Context context = getContext();
        int installedCount = 0;
        int updateCount = 0;
        for (ModuleManager.Module module : catalogModules) {
            if (!ModuleManager.isInstalled(context, module.id)) continue;
            installedCount++;
            String installedVersion = ModuleManager.getInstalledVersion(context, module.id);
            if (module.version != null && !module.version.equals(installedVersion)) updateCount++;
        }
        String used = ModuleManager.formatSize(ModuleManager.getInstalledTotalBytes(context));
        String base = getString(R.string.module_market_summary, installedCount, catalogModules.size(), used);
        summaryView.setText(base + getString(R.string.module_summary_queue, ModuleManager.getActiveCount(), ModuleManager.getQueuedCount()));
        if (tabLayout != null && tabLayout.getTabAt(1) != null) {
            if (updateCount > 0) {
                tabLayout.getTabAt(1).setText(getString(R.string.module_tab_installed_update_badge, installedCount, updateCount));
            }
            else {
                tabLayout.getTabAt(1).setText(getString(R.string.module_tab_installed_badge, installedCount));
            }
        }
        if (updateAllButton != null) {
            boolean showUpdateAll = updateCount > 0 && tabLayout != null && tabLayout.getSelectedTabPosition() == 1;
            updateAllButton.setVisibility(showUpdateAll ? View.VISIBLE : View.GONE);
            if (showUpdateAll) updateAllButton.setText(getString(R.string.module_update_all_count, updateCount));
        }
    }

    private class ModuleAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
        private static final int TYPE_HEADER = 0;
        private static final int TYPE_MODULE = 1;
        private static final int TYPE_PLACEHOLDER = 2;

        private class Placeholder {
            final String text;

            Placeholder(String text) {
                this.text = text;
            }
        }
        private final ArrayList<ModuleManager.Module> modules = new ArrayList<>();
        private final ArrayList<Object> rows = new ArrayList<>();
        private final HashMap<String, Integer> progressMap = new HashMap<>();
        private final HashMap<String, ModuleManager.DownloadState> stateMap = new HashMap<>();
        private int currentTab;

        public void setModules(List<ModuleManager.Module> list) {
            modules.clear();
            modules.addAll(list);
            rebuildRows();
            notifyDataSetChanged();
        }

        private void switchTab(int position) {
            currentTab = position;
            rebuildRows();
            notifyDataSetChanged();
            updateSummary();
        }

        private void rebuildRows() {
            rows.clear();
            Context context = requireContext();
            List<String> order = ModuleManager.getCategoryOrder(context);
            for (String category : order) {
                ArrayList<ModuleManager.Module> group = new ArrayList<>();
                for (ModuleManager.Module module : modules) {
                    if (!category.equals(module.category)) continue;
                    if (currentTab == 1 && !ModuleManager.isInstalled(context, module.id)) continue;
                    group.add(module);
                }
                String title = ModuleManager.getCategoryName(context, category);
                if (group.isEmpty()) {
                    if (currentTab == 0 && ModuleManager.CATEGORY_APP.equals(category)) {
                        rows.add(title);
                        rows.add(new Placeholder(getString(R.string.module_app_empty_hint)));
                    }
                    continue;
                }
                if (currentTab == 1) title = getString(R.string.module_category_header, title, group.size());
                rows.add(title);
                rows.addAll(group);
            }
            boolean empty = rows.isEmpty();
            emptyView.setVisibility(empty ? View.VISIBLE : View.GONE);
            recyclerView.setVisibility(empty ? View.GONE : View.VISIBLE);
        }

        @Override
        public int getItemViewType(int position) {
            Object row = rows.get(position);
            if (row instanceof String) return TYPE_HEADER;
            if (row instanceof Placeholder) return TYPE_PLACEHOLDER;
            return TYPE_MODULE;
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
            if (viewType == TYPE_PLACEHOLDER) {
                return new PlaceholderHolder(inflater.inflate(R.layout.module_market_placeholder, parent, false));
            }
            return new ModuleHolder(inflater.inflate(R.layout.module_market_item, parent, false));
        }

        @Override
        public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
            Object row = rows.get(position);
            if (row instanceof String) {
                ((HeaderHolder)holder).title.setText((String)row);
            }
            else if (row instanceof Placeholder) {
                ((PlaceholderHolder)holder).text.setText(((Placeholder)row).text);
            }
            else {
                bindModule((ModuleHolder)holder, (ModuleManager.Module)row);
            }
        }

        private ModuleManager.DownloadState stateOf(ModuleManager.Module module) {
            ModuleManager.DownloadState state = stateMap.get(module.id);
            return state != null ? state : ModuleManager.getState(module.id);
        }

        private boolean hasUpdate(Context context, ModuleManager.Module module) {
            if (!ModuleManager.isInstalled(context, module.id)) return false;
            String installedVersion = ModuleManager.getInstalledVersion(context, module.id);
            return module.version != null && !module.version.equals(installedVersion);
        }

        private void bindModule(ModuleHolder holder, ModuleManager.Module module) {
            Context context = holder.itemView.getContext();
            holder.name.setText(module.name);
            holder.required.setVisibility(module.required ? View.VISIBLE : View.GONE);
            if (module.isApp()) {
                holder.badge.setVisibility(View.VISIBLE);
                holder.badge.setText(module.isInstaller() ? R.string.module_app_badge_installer : R.string.module_app_badge_portable);
            }
            else {
                holder.badge.setVisibility(View.GONE);
            }
            holder.description.setText(module.description);

            boolean installed = ModuleManager.isInstalled(context, module.id);
            String installedVersion = ModuleManager.getInstalledVersion(context, module.id);
            String status = installed ? getString(R.string.module_status_installed, installedVersion != null ? installedVersion : "") : getString(R.string.module_status_not_installed);
            String meta = getString(R.string.module_meta_format, module.version, ModuleManager.formatSize(module.size), status);
            if (installed && module.isApp()) {
                int builtinCount = BuiltinAppManager.countContainersUsing(context, module.id);
                if (builtinCount > 0) meta += " · " + getString(R.string.module_app_builtin_in, builtinCount);
            }
            holder.meta.setText(meta);

            ModuleManager.DownloadState state = stateOf(module);
            int percent = progressMap.containsKey(module.id) ? progressMap.get(module.id) : 0;

            boolean active = state == ModuleManager.DownloadState.DOWNLOADING || state == ModuleManager.DownloadState.QUEUED;
            holder.progressLayout.setVisibility(active || state == ModuleManager.DownloadState.PAUSED || state == ModuleManager.DownloadState.FAILED ? View.VISIBLE : View.GONE);
            holder.progressBar.setProgress(percent);

            switch (state) {
                case QUEUED:
                    holder.progressText.setText(R.string.module_waiting);
                    holder.primaryButton.setEnabled(true);
                    holder.primaryButton.setText(R.string.module_priority);
                    holder.primaryButton.setOnClickListener((v) -> prioritize(module));
                    holder.secondaryButton.setVisibility(View.VISIBLE);
                    holder.secondaryButton.setText(R.string.module_cancel);
                    holder.secondaryButton.setOnClickListener((v) -> cancel(module));
                    break;
                case DOWNLOADING:
                    holder.progressText.setText(getString(R.string.module_progress_format, percent));
                    holder.primaryButton.setEnabled(true);
                    holder.primaryButton.setText(R.string.module_pause);
                    holder.primaryButton.setOnClickListener((v) -> pause(module));
                    holder.secondaryButton.setVisibility(View.VISIBLE);
                    holder.secondaryButton.setText(R.string.module_cancel);
                    holder.secondaryButton.setOnClickListener((v) -> cancel(module));
                    break;
                case PAUSED:
                    holder.progressText.setText(R.string.module_paused);
                    holder.primaryButton.setEnabled(true);
                    holder.primaryButton.setText(R.string.module_resume);
                    holder.primaryButton.setOnClickListener((v) -> resume(module));
                    holder.secondaryButton.setVisibility(View.VISIBLE);
                    holder.secondaryButton.setText(R.string.module_cancel);
                    holder.secondaryButton.setOnClickListener((v) -> cancel(module));
                    break;
                case FAILED:
                    holder.progressText.setText(R.string.module_download_failed_short);
                    holder.primaryButton.setEnabled(true);
                    holder.primaryButton.setText(R.string.module_retry);
                    holder.primaryButton.setOnClickListener((v) -> enqueue(module));
                    holder.secondaryButton.setVisibility(View.VISIBLE);
                    holder.secondaryButton.setText(R.string.module_cancel);
                    holder.secondaryButton.setOnClickListener((v) -> cancel(module));
                    break;
                case COMPLETED:
                case IDLE:
                default:
                    if (installed) {
                        boolean hasUpdate = hasUpdate(context, module);
                        holder.primaryButton.setEnabled(true);
                        holder.primaryButton.setText(hasUpdate ? R.string.module_update : R.string.module_uninstall);
                        holder.primaryButton.setOnClickListener(hasUpdate ? (v) -> enqueue(module) : (v) -> confirmRemove(module));
                        holder.secondaryButton.setVisibility(View.GONE);
                    }
                    else {
                        holder.primaryButton.setEnabled(true);
                        holder.primaryButton.setText(R.string.module_download);
                        holder.primaryButton.setOnClickListener((v) -> enqueue(module));
                        holder.secondaryButton.setVisibility(View.GONE);
                    }
                    break;
            }
        }

        private void startRequiredDownloads() {
            if (!isAdded() || !autoInstallRequired) return;
            ArrayList<ModuleManager.Module> missing = ModuleManager.getMissingRequiredModules(requireContext());
            for (ModuleManager.Module module : missing) {
                enqueue(module);
            }
        }

        private int findPosition(ModuleManager.Module module) {
            for (int i = 0; i < rows.size(); i++) {
                if (rows.get(i) == module) return i;
            }
            return -1;
        }

        private void refreshPosition(ModuleManager.Module module) {
            int pos = findPosition(module);
            if (pos >= 0) notifyItemChanged(pos);
        }

        private ModuleManager.DownloadCallback callbackFor(final ModuleManager.Module module) {
            return new ModuleManager.DownloadCallback() {
                @Override
                public void onProgress(int percent) {
                    progressMap.put(module.id, percent);
                    stateMap.put(module.id, ModuleManager.DownloadState.DOWNLOADING);
                    refreshPosition(module);
                }

                @Override
                public void onState(ModuleManager.DownloadState state) {
                    stateMap.put(module.id, state);
                    if (state != ModuleManager.DownloadState.DOWNLOADING) progressMap.remove(module.id);
                    refreshPosition(module);
                    updateSummary();
                }

                @Override
                public void onComplete(boolean success, String error) {
                    progressMap.remove(module.id);
                    if (success) {
                        stateMap.put(module.id, ModuleManager.DownloadState.COMPLETED);
                    }
                    else if ("已取消".equals(error)) {
                        stateMap.put(module.id, ModuleManager.DownloadState.IDLE);
                    }
                    else {
                        stateMap.put(module.id, ModuleManager.DownloadState.FAILED);
                    }
                    refreshPosition(module);
                    if (!isAdded()) return;
                    updateSummary();
                    Context context = getContext();
                    if (context == null) return;
                    if (success) {
                        rebuildRows();
                        notifyDataSetChanged();
                        AppUtils.showToast(context, getString(R.string.module_download_success, module.name));
                        if ("runtime-rootfs".equals(module.id) && getActivity() instanceof MainActivity) {
                            RootFSInstaller.installIfNeeded((MainActivity)getActivity());
                        }
                    }
                    else if (!"已取消".equals(error)) {
                        AppUtils.showToast(context, getString(R.string.module_download_failed, error != null ? error : ""));
                    }
                }
            };
        }

        private void enqueue(ModuleManager.Module module) {
            stateMap.put(module.id, ModuleManager.DownloadState.QUEUED);
            progressMap.remove(module.id);
            ModuleManager.enqueueDownload(requireContext().getApplicationContext(), module, callbackFor(module));
        }

        private void enqueueAllUpdates() {
            Context context = getContext();
            if (context == null) return;
            for (ModuleManager.Module module : modules) {
                if (hasUpdate(context, module)) enqueue(module);
            }
            rebuildRows();
            notifyDataSetChanged();
            updateSummary();
        }

        private void pause(ModuleManager.Module module) {
            ModuleManager.pause(module.id);
        }

        private void resume(ModuleManager.Module module) {
            ModuleManager.resume(module.id);
        }

        private void cancel(ModuleManager.Module module) {
            ModuleManager.cancel(module.id);
        }

        private void prioritize(ModuleManager.Module module) {
            ModuleManager.prioritize(requireContext(), module.id);
        }

        private void confirmRemove(final ModuleManager.Module module) {
            if (!isAdded()) return;
            Context context = getContext();
            if (context == null) return;
            final int linkedContainers = module.isApp() ? BuiltinAppManager.countContainersUsing(context, module.id) : 0;
            if (linkedContainers > 0) {
                ContentDialog dialog = new ContentDialog(context);
                dialog.setCancelable(false);
                dialog.setMessage(context.getString(R.string.module_app_remove_confirm, module.name, linkedContainers), R.drawable.content_dialog_type_confirm);
                dialog.setOnConfirmCallback(() -> performRemove(module, linkedContainers));
                dialog.show();
            }
            else {
                ContentDialog.confirm(context, R.string.module_remove_confirm, () -> performRemove(module, 0));
            }
        }

        private void performRemove(final ModuleManager.Module module, int linkedContainers) {
            if (!isAdded()) return;
            Context context = getContext();
            if (context == null) return;
            int releasedContainers = 0;
            if (module.isApp() && linkedContainers > 0) {
                releasedContainers = BuiltinAppManager.releaseModule(context, module.id);
            }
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
                if (releasedContainers > 0) {
                    AppUtils.showToast(context, getString(R.string.module_app_remove_note, module.name, releasedContainers));
                }
                else {
                    AppUtils.showToast(context, getString(R.string.module_remove_success, module.name));
                }
            }
            else {
                AppUtils.showToast(context, getString(R.string.module_remove_failed, module.name));
            }
            stateMap.remove(module.id);
            progressMap.remove(module.id);
            rebuildRows();
            notifyDataSetChanged();
            updateSummary();
        }

        private class HeaderHolder extends RecyclerView.ViewHolder {
            private final TextView title;

            private HeaderHolder(View view) {
                super(view);
                title = view.findViewById(R.id.TVHeader);
            }
        }

        private class PlaceholderHolder extends RecyclerView.ViewHolder {
            private final TextView text;

            private PlaceholderHolder(View view) {
                super(view);
                text = view.findViewById(R.id.TVPlaceholder);
            }
        }

        private class ModuleHolder extends RecyclerView.ViewHolder {
            private final TextView name;
            private final TextView required;
            private final TextView badge;
            private final TextView meta;
            private final TextView description;
            private final Button primaryButton;
            private final Button secondaryButton;
            private final LinearLayout progressLayout;
            private final ProgressBar progressBar;
            private final TextView progressText;

            private ModuleHolder(View view) {
                super(view);
                name = view.findViewById(R.id.TVName);
                required = view.findViewById(R.id.TVRequired);
                badge = view.findViewById(R.id.TVBadge);
                meta = view.findViewById(R.id.TVMeta);
                description = view.findViewById(R.id.TVDescription);
                primaryButton = view.findViewById(R.id.BTAction);
                secondaryButton = view.findViewById(R.id.BTActionSecondary);
                progressLayout = view.findViewById(R.id.LLProgress);
                progressBar = view.findViewById(R.id.PBProgress);
                progressText = view.findViewById(R.id.TVProgress);
            }
        }
    }
}
