package com.winlator.display;

import android.annotation.SuppressLint;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.winlator.R;
import com.winlator.core.UnitUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** 移动端简化模式的启动器：按系统应用、外部应用、最近使用、收藏分组展示并支持搜索。 */
@SuppressLint("ViewConstructor")
public class MobileLauncherView extends LinearLayout {
    private enum Category { ALL, SYSTEM, EXTERNAL, RECENT, FAVORITES }

    private final DisplayController controller;
    private final EditText searchInput;
    private final LinearLayout tabRow;
    private final RecyclerView recyclerView;
    private final TextView emptyView;
    private final AppAdapter adapter;
    private final List<TextView> tabViews = new ArrayList<>();
    private final Category[] categories = Category.values();
    private Category currentCategory = Category.ALL;
    private String searchQuery = "";

    public MobileLauncherView(DisplayController controller) {
        super(controller.getActivity());
        this.controller = controller;
        setOrientation(VERTICAL);
        setBackgroundColor(ShellTokens.BAR_SOLID);
        setClickable(true);
        setOnClickListener(v -> {});
        setLayoutParams(new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        int pad = (int)UnitUtils.dpToPx(12);

        LinearLayout header = new LinearLayout(controller.getActivity());
        header.setOrientation(HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(pad, (int)UnitUtils.dpToPx(6), pad, (int)UnitUtils.dpToPx(6));
        header.setBackgroundColor(ShellTokens.BAR_SOLID);

        TextView title = new TextView(controller.getActivity());
        title.setText(R.string.app_list_title);
        title.setTextColor(Color.WHITE);
        title.setTextSize(17);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        header.addView(title, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        searchInput = new EditText(controller.getActivity());
        searchInput.setHint(R.string.search_apps_hint);
        searchInput.setHintTextColor(ShellTokens.TEXT_DISABLED);
        searchInput.setTextColor(ShellTokens.TEXT_PRIMARY);
        searchInput.setTextSize(14);
        searchInput.setSingleLine(true);
        searchInput.setBackgroundColor(ShellTokens.INPUT_BG);
        searchInput.setPadding((int)UnitUtils.dpToPx(10), (int)UnitUtils.dpToPx(6), (int)UnitUtils.dpToPx(10), (int)UnitUtils.dpToPx(6));
        LinearLayout.LayoutParams searchParams = new LinearLayout.LayoutParams(0, (int)UnitUtils.dpToPx(36), 1.0f);
        searchParams.leftMargin = pad;
        searchParams.rightMargin = pad;
        header.addView(searchInput, searchParams);
        searchInput.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                searchQuery = s != null ? s.toString().trim().toLowerCase(Locale.ROOT) : "";
                refresh();
            }

            @Override
            public void afterTextChanged(Editable s) {}
        });

        TextView modeButton = createHeaderButton(controller.getActivity().getString(R.string.mode_to_desktop));
        modeButton.setOnClickListener(v -> controller.toggleMode());
        header.addView(modeButton);

        TextView menuButton = createHeaderButton("≡");
        menuButton.setTextSize(20);
        menuButton.setOnClickListener(v -> controller.openDrawer());
        header.addView(menuButton);

        addView(header, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (int)UnitUtils.dpToPx(52)));

        HorizontalScrollView tabScroll = new HorizontalScrollView(controller.getActivity());
        tabScroll.setHorizontalScrollBarEnabled(false);
        tabScroll.setBackgroundColor(ShellTokens.BAR_SOLID);
        tabRow = new LinearLayout(controller.getActivity());
        tabRow.setOrientation(HORIZONTAL);
        tabRow.setGravity(Gravity.CENTER_VERTICAL);
        tabScroll.addView(tabRow, new HorizontalScrollView.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT));
        addView(tabScroll, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (int)UnitUtils.dpToPx(42)));

        int[] tabTitles = {R.string.tab_all, R.string.tab_system, R.string.tab_external, R.string.tab_recent, R.string.tab_favorites};
        for (int i = 0; i < tabTitles.length; i++) {
            final Category category = categories[i];
            TextView tab = new TextView(controller.getActivity());
            tab.setText(tabTitles[i]);
            tab.setTextSize(14);
            tab.setPadding((int)UnitUtils.dpToPx(16), 0, (int)UnitUtils.dpToPx(16), 0);
            tab.setGravity(Gravity.CENTER);
            tab.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT));
            tab.setOnClickListener(v -> {
                currentCategory = category;
                updateTabs();
                refresh();
            });
            tabRow.addView(tab);
            tabViews.add(tab);
        }

        FrameLayout content = new FrameLayout(controller.getActivity());
        recyclerView = new RecyclerView(controller.getActivity());
        recyclerView.setLayoutManager(new LinearLayoutManager(controller.getActivity()));
        recyclerView.setBackgroundColor(Color.TRANSPARENT);
        recyclerView.setPadding(pad, pad, pad, pad);
        recyclerView.setClipToPadding(false);
        adapter = new AppAdapter();
        recyclerView.setAdapter(adapter);
        content.addView(recyclerView, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        emptyView = new TextView(controller.getActivity());
        emptyView.setText(R.string.no_apps_found);
        emptyView.setTextColor(0xFF9E9E9E);
        emptyView.setTextSize(16);
        emptyView.setGravity(Gravity.CENTER);
        emptyView.setVisibility(GONE);
        content.addView(emptyView, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        addView(content, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1.0f));

        updateTabs();
        refresh();
    }

    private TextView createHeaderButton(String text) {
        TextView view = new TextView(controller.getActivity());
        view.setText(text);
        view.setTextColor(Color.WHITE);
        view.setTextSize(14);
        view.setGravity(Gravity.CENTER);
        view.setPadding((int)UnitUtils.dpToPx(10), 0, (int)UnitUtils.dpToPx(10), 0);
        view.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, (int)UnitUtils.dpToPx(36)));
        return view;
    }

    private void updateTabs() {
        for (int i = 0; i < tabViews.size(); i++) {
            TextView tab = tabViews.get(i);
            boolean selected = categories[i] == currentCategory;
            tab.setTextColor(selected ? ShellTokens.INDICATOR : ShellTokens.TEXT_SECONDARY);
            tab.setTypeface(selected ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            tab.setBackgroundColor(selected ? ShellTokens.ACTIVE : Color.TRANSPARENT);
        }
    }

    public void refresh() {
        AppDirectory directory = controller.getDirectory();
        ArrayList<Entry> entries = new ArrayList<>();
        switch (currentCategory) {
            case SYSTEM:
                addSection(entries, R.string.tab_system, filter(directory.getSystemApps()));
                break;
            case EXTERNAL:
                addSection(entries, R.string.tab_external, filter(directory.getExternalApps()));
                break;
            case RECENT:
                addSection(entries, R.string.tab_recent, filter(directory.getRecentApps()));
                break;
            case FAVORITES:
                addSection(entries, R.string.tab_favorites, filter(directory.getFavoriteApps()));
                break;
            case ALL:
            default:
                addSection(entries, R.string.tab_system, filter(directory.getSystemApps()));
                addSection(entries, R.string.builtin_apps, filter(directory.getInternalApps()));
                addSection(entries, R.string.tab_external, filter(directory.getExternalApps()));
                break;
        }
        adapter.setEntries(entries);
        emptyView.setVisibility(entries.isEmpty() ? VISIBLE : GONE);
        recyclerView.setVisibility(entries.isEmpty() ? GONE : VISIBLE);
    }

    private List<AppDescriptor> filter(List<AppDescriptor> apps) {
        ArrayList<AppDescriptor> result = new ArrayList<>();
        if (apps == null) return result;
        for (AppDescriptor app : apps) {
            if (searchQuery.isEmpty() || app.name.toLowerCase(Locale.ROOT).contains(searchQuery)
                    || app.appId.toLowerCase(Locale.ROOT).contains(searchQuery)) {
                result.add(app);
            }
        }
        return result;
    }

    private void addSection(ArrayList<Entry> entries, int titleRes, List<AppDescriptor> apps) {
        if (apps == null || apps.isEmpty()) return;
        entries.add(Entry.header(controller.getActivity().getString(titleRes)));
        for (AppDescriptor app : apps) entries.add(Entry.app(app));
    }

    private int categoryLabelRes(AppDescriptor app) {
        if (app.isSystem()) return R.string.tab_system;
        if (app.isInternal() || app.isBuiltin()) return R.string.builtin_apps;
        return R.string.tab_external;
    }

    private static class Entry {
        final boolean header;
        final String title;
        final AppDescriptor app;

        private Entry(boolean header, String title, AppDescriptor app) {
            this.header = header;
            this.title = title;
            this.app = app;
        }

        static Entry header(String title) {
            return new Entry(true, title, null);
        }

        static Entry app(AppDescriptor app) {
            return new Entry(false, null, app);
        }
    }

    private class AppAdapter extends RecyclerView.Adapter<AppAdapter.ViewHolder> {
        private final ArrayList<Entry> entries = new ArrayList<>();

        void setEntries(List<Entry> items) {
            entries.clear();
            if (items != null) entries.addAll(items);
            notifyDataSetChanged();
        }

        @Override
        public int getItemViewType(int position) {
            return entries.get(position).header ? 0 : 1;
        }

        @NonNull
        @Override
        public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            if (viewType == 0) {
                TextView section = new TextView(controller.getActivity());
                section.setTextColor(ShellTokens.TEXT_SECONDARY);
                section.setTextSize(12);
                section.setTypeface(Typeface.DEFAULT_BOLD);
                section.setPadding((int)UnitUtils.dpToPx(6), (int)UnitUtils.dpToPx(12), (int)UnitUtils.dpToPx(6), (int)UnitUtils.dpToPx(6));
                RecyclerView.LayoutParams sectionParams = new RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                section.setLayoutParams(sectionParams);
                return new ViewHolder(section, true);
            }

            LinearLayout card = new LinearLayout(controller.getActivity());
            card.setOrientation(LinearLayout.HORIZONTAL);
            card.setGravity(Gravity.CENTER_VERTICAL);
            card.setClickable(true);
            card.setBackgroundResource(R.drawable.app_icon_cell_background);
            GradientDrawable background = new GradientDrawable();
            background.setColor(ShellTokens.CARD_BG);
            background.setCornerRadius(ShellTokens.dp(ShellTokens.TILE_RADIUS_DP));
            card.setBackground(background);

            AppIconView icon = new AppIconView(controller.getActivity());
            card.addView(icon, new LinearLayout.LayoutParams((int)UnitUtils.dpToPx(40), (int)UnitUtils.dpToPx(40)));

            LinearLayout textWrap = new LinearLayout(controller.getActivity());
            textWrap.setOrientation(LinearLayout.VERTICAL);
            textWrap.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            TextView name = new TextView(controller.getActivity());
            name.setTextColor(Color.WHITE);
            name.setTextSize(14);
            name.setMaxLines(1);
            name.setEllipsize(TextUtils.TruncateAt.END);
            TextView subtitle = new TextView(controller.getActivity());
            subtitle.setTextColor(0xFFB0BEC5);
            subtitle.setTextSize(11);
            LinearLayout.LayoutParams subtitleParams = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            subtitleParams.topMargin = (int)UnitUtils.dpToPx(2);
            textWrap.addView(name);
            textWrap.addView(subtitle, subtitleParams);
            card.addView(textWrap, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.0f));

            TextView status = new TextView(controller.getActivity());
            status.setTextSize(11);
            status.setGravity(Gravity.CENTER);
            card.addView(status, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            RecyclerView.LayoutParams layoutParams = new RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            int margin = (int)UnitUtils.dpToPx(6);
            layoutParams.setMargins(0, margin, 0, margin);
            card.setLayoutParams(layoutParams);
            return new ViewHolder(card, false, icon, name, subtitle, status);
        }

        @Override
        public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
            Entry entry = entries.get(position);
            if (entry.header) {
                holder.sectionTitle.setText(entry.title);
                return;
            }
            final AppDescriptor app = entry.app;
            final AppTask task = controller.getTaskManager().getTaskByAppId(app.appId);
            boolean running = task != null && task.state != AppTask.State.STOPPED;
            Bitmap preview = task != null ? task.preview : null;

            holder.icon.setApp(app, controller.getDirectory(), 40, true);
            if (preview != null) holder.icon.setPreview(preview);
            holder.name.setText(app.name);
            holder.subtitle.setText(categoryLabelRes(app) == R.string.builtin_apps
                    ? controller.getActivity().getString(R.string.builtin_apps)
                    : controller.getActivity().getString(categoryLabelRes(app)));

            if (running) {
                holder.status.setText(R.string.task_running);
                holder.status.setTextColor(0xFF81C784);
            }
            else if (app.isNativePageAvailable()) {
                holder.status.setText(R.string.tab_system);
                holder.status.setTextColor(0xFF90CAF9);
            }
            else {
                holder.status.setText("");
                holder.status.setTextColor(Color.TRANSPARENT);
            }

            holder.itemView.setOnClickListener(v -> controller.launchApp(app));
            holder.itemView.setOnLongClickListener(v -> {
                PopupMenu menu = new PopupMenu(controller.getActivity(), v);
                menu.getMenu().add(R.string.open_app);
                boolean favorite = controller.getDirectory().isFavorite(app.appId);
                menu.getMenu().add(favorite ? R.string.favorite_remove : R.string.favorite_add);
                if (running) menu.getMenu().add(R.string.close_task);
                menu.setOnMenuItemClickListener(item -> {
                    String title = item.getTitle().toString();
                    if (title.equals(controller.getActivity().getString(R.string.open_app))) {
                        controller.launchApp(app);
                    }
                    else if (title.equals(controller.getActivity().getString(R.string.close_task))) {
                        if (task != null) controller.stopTask(task);
                    }
                    else {
                        controller.toggleFavorite(app);
                    }
                    return true;
                });
                menu.show();
                return true;
            });
        }

        @Override
        public int getItemCount() {
            return entries.size();
        }

        class ViewHolder extends RecyclerView.ViewHolder {
            final boolean header;
            final TextView sectionTitle;
            final AppIconView icon;
            final TextView name;
            final TextView subtitle;
            final TextView status;

            ViewHolder(View itemView, boolean header) {
                super(itemView);
                this.header = header;
                this.sectionTitle = (TextView) itemView;
                this.icon = null;
                this.name = null;
                this.subtitle = null;
                this.status = null;
            }

            ViewHolder(View itemView, boolean header, AppIconView icon, TextView name, TextView subtitle, TextView status) {
                super(itemView);
                this.header = header;
                this.sectionTitle = null;
                this.icon = icon;
                this.name = name;
                this.subtitle = subtitle;
                this.status = status;
            }
        }
    }
}
