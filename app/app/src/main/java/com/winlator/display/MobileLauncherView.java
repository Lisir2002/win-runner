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
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.GridLayoutManager;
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
        setBackgroundColor(Color.parseColor("#14181c"));
        setClickable(true);
        setOnClickListener(v -> {});
        setLayoutParams(new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        int pad = (int)UnitUtils.dpToPx(12);

        LinearLayout header = new LinearLayout(controller.getActivity());
        header.setOrientation(HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(pad, (int)UnitUtils.dpToPx(6), pad, (int)UnitUtils.dpToPx(6));
        header.setBackgroundColor(Color.parseColor("#1b1e21"));

        TextView title = new TextView(controller.getActivity());
        title.setText(R.string.app_list_title);
        title.setTextColor(Color.WHITE);
        title.setTextSize(17);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        header.addView(title, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        searchInput = new EditText(controller.getActivity());
        searchInput.setHint(R.string.search_apps_hint);
        searchInput.setHintTextColor(0xFF9E9E9E);
        searchInput.setTextColor(Color.WHITE);
        searchInput.setTextSize(14);
        searchInput.setSingleLine(true);
        searchInput.setBackgroundColor(Color.parseColor("#232a31"));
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
        tabScroll.setBackgroundColor(Color.parseColor("#1b1e21"));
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
        recyclerView.setLayoutManager(new GridLayoutManager(controller.getActivity(), 4));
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
            tab.setTextColor(selected ? 0xFF4FC3F7 : 0xFFB0BEC5);
            tab.setTypeface(selected ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            tab.setBackgroundColor(selected ? 0x332196F3 : Color.TRANSPARENT);
        }
    }

    public void refresh() {
        AppDirectory directory = controller.getDirectory();
        ArrayList<AppDescriptor> apps = new ArrayList<>();
        switch (currentCategory) {
            case SYSTEM:
                apps.addAll(directory.getSystemApps());
                break;
            case EXTERNAL:
                apps.addAll(directory.getExternalApps());
                break;
            case RECENT:
                apps.addAll(directory.getRecentApps());
                break;
            case FAVORITES:
                apps.addAll(directory.getFavoriteApps());
                break;
            case ALL:
            default:
                apps.addAll(directory.getSystemApps());
                apps.addAll(directory.getExternalApps());
                break;
        }
        if (!searchQuery.isEmpty()) {
            ArrayList<AppDescriptor> filtered = new ArrayList<>();
            for (AppDescriptor app : apps) {
                if (app.name.toLowerCase(Locale.ROOT).contains(searchQuery) || app.appId.toLowerCase(Locale.ROOT).contains(searchQuery)) {
                    filtered.add(app);
                }
            }
            apps = filtered;
        }
        adapter.setApps(apps);
        emptyView.setVisibility(apps.isEmpty() ? VISIBLE : GONE);
        recyclerView.setVisibility(apps.isEmpty() ? GONE : VISIBLE);
    }

    private class AppAdapter extends RecyclerView.Adapter<AppAdapter.ViewHolder> {
        private final ArrayList<AppDescriptor> items = new ArrayList<>();

        void setApps(List<AppDescriptor> apps) {
            items.clear();
            if (apps != null) items.addAll(apps);
            notifyDataSetChanged();
        }

        @NonNull
        @Override
        public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            LinearLayout card = new LinearLayout(controller.getActivity());
            card.setOrientation(LinearLayout.VERTICAL);
            card.setGravity(Gravity.CENTER_HORIZONTAL);
            int pad = (int)UnitUtils.dpToPx(8);
            card.setPadding(pad, pad, pad, pad);
            GradientDrawable background = new GradientDrawable();
            background.setColor(0xFF1E242B);
            background.setCornerRadius(UnitUtils.dpToPx(10));
            card.setBackground(background);

            FrameLayout imageWrap = new FrameLayout(controller.getActivity());
            int imageSize = (int)UnitUtils.dpToPx(72);
            card.addView(imageWrap, new LinearLayout.LayoutParams(imageSize, imageSize));

            ImageView image = new ImageView(controller.getActivity());
            image.setScaleType(ImageView.ScaleType.CENTER_CROP);
            imageWrap.addView(image, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

            ImageView badge = new ImageView(controller.getActivity());
            badge.setImageResource(R.drawable.icon_container);
            badge.setVisibility(GONE);

            TextView name = new TextView(controller.getActivity());
            name.setTextColor(Color.WHITE);
            name.setTextSize(12);
            name.setGravity(Gravity.CENTER);
            name.setMaxLines(2);
            name.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams nameParams = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            nameParams.topMargin = (int)UnitUtils.dpToPx(6);
            card.addView(name, nameParams);

            TextView badgeText = new TextView(controller.getActivity());
            badgeText.setText(R.string.task_running);
            badgeText.setTextColor(0xFF81C784);
            badgeText.setTextSize(10);
            badgeText.setGravity(Gravity.CENTER);
            card.addView(badgeText);

            RecyclerView.LayoutParams layoutParams = new RecyclerView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            int margin = (int)UnitUtils.dpToPx(4);
            layoutParams.setMargins(margin, margin, margin, margin);
            card.setLayoutParams(layoutParams);

            ViewHolder holder = new ViewHolder(card, image, badge, name, badgeText);
            return holder;
        }

        @Override
        public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
            final AppDescriptor app = items.get(position);
            final AppTask task = controller.getTaskManager().getTaskByAppId(app.appId);
            boolean running = task != null && task.state != AppTask.State.STOPPED;
            Bitmap preview = task != null ? task.preview : null;
            if (preview != null) {
                holder.image.setScaleType(ImageView.ScaleType.CENTER_CROP);
                holder.image.setImageBitmap(preview);
            }
            else {
                holder.image.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
                holder.image.setImageResource(app.iconResId != 0 ? app.iconResId : R.drawable.icon_shortcut);
            }
            holder.name.setText(app.name);
            holder.badgeText.setVisibility(running ? VISIBLE : GONE);
            if (app.isNativePageAvailable()) {
                holder.badgeText.setTextColor(0xFF81C784);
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
            return items.size();
        }

        class ViewHolder extends RecyclerView.ViewHolder {
            final ImageView image;
            final ImageView badge;
            final TextView name;
            final TextView badgeText;

            ViewHolder(View itemView, ImageView image, ImageView badge, TextView name, TextView badgeText) {
                super(itemView);
                this.image = image;
                this.badge = badge;
                this.name = name;
                this.badgeText = badgeText;
            }
        }
    }
}