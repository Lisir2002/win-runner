package com.winlator.page;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.ImageButton;
import android.widget.LinearLayout;

import com.winlator.R;
import com.winlator.core.AppUtils;
import com.winlator.core.Callback;
import com.winlator.core.LogManager;
import com.winlator.widget.LogView;

import java.io.File;

/**
 * 会话内日志独立页：以覆盖层形式叠加在 Wine 画布之上，
 * 展示内存环形缓冲与持久化日志，并保留清空、暂停、导出操作。
 */
public class SessionLogsPage extends SessionPage implements Callback<String> {
    private final LogView logView;
    private boolean paused = false;

    public SessionLogsPage(Context context) {
        super(context);
        setPageTitle(R.string.logs);
        View content = setPageContent(R.layout.session_logs_page);
        logView = content.findViewById(R.id.LogView);

        LinearLayout bottomPanel = getBottomBarPanel();
        hideConfirmButton();
        hideCancelButton();
        View toolbarView = LayoutInflater.from(context).inflate(R.layout.debug_toolbar, bottomPanel, false);

        toolbarView.findViewById(R.id.BTClear).setOnClickListener((v) -> {
            LogManager.clearLogs();
            logView.clear();
            AppUtils.showToast(context, context.getString(R.string.logs_cleared));
        });

        ImageButton pauseButton = toolbarView.findViewById(R.id.BTPause);
        pauseButton.setOnClickListener((v) -> {
            paused = !paused;
            ((ImageButton) v).setImageResource(paused ? R.drawable.icon_play : R.drawable.icon_pause);
        });

        toolbarView.findViewById(R.id.BTExport).setOnClickListener((v) -> {
            File exported = LogManager.exportToPublicDocument();
            if (exported != null) {
                AppUtils.showToast(context, context.getString(R.string.logs_exported_to) + " " + exported.getPath());
            }
        });
        bottomPanel.addView(toolbarView);

        reloadHistory();
    }

    /** 重新加载环形缓冲与全部持久化日志（会话归档、崩溃报告、退出堆栈）。 */
    public void reloadHistory() {
        logView.clear();
        appendText(LogManager.recentText());
        appendText(LogManager.readAllPersistedText());
    }

    private void appendText(String text) {
        for (String line : text.split("\n")) {
            if (!line.isEmpty()) logView.append(line);
        }
    }

    @Override
    public void call(String line) {
        if (!paused) logView.append(line + "\n");
    }
}
