package com.winlator;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.LinearLayout;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.fragment.app.Fragment;

import com.winlator.core.AppUtils;
import com.winlator.core.Callback;
import com.winlator.core.LogManager;
import com.winlator.core.ProcessHelper;
import com.winlator.widget.LogView;

import java.io.File;

/**
 * 主界面日志独立页：展示历史日志与实时会话日志，支持清空、暂停和导出。
 */
public class LogsFragment extends Fragment implements Callback<String> {
    private LogView logView;
    private boolean paused = false;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.logs_fragment, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        if (getActivity() instanceof AppCompatActivity) {
            ((AppCompatActivity)getActivity()).getSupportActionBar().setTitle(R.string.logs);
        }

        logView = view.findViewById(R.id.LogView);
        LinearLayout bottomPanel = view.findViewById(R.id.LLBottomBarPanel);
        View toolbarView = LayoutInflater.from(requireContext()).inflate(R.layout.debug_toolbar, bottomPanel, false);

        toolbarView.findViewById(R.id.BTClear).setOnClickListener((v) -> {
            LogManager.clearLogs();
            logView.clear();
            AppUtils.showToast(requireContext(), getString(R.string.logs_cleared));
        });

        ImageButton pauseButton = toolbarView.findViewById(R.id.BTPause);
        pauseButton.setOnClickListener((v) -> {
            paused = !paused;
            ((ImageButton)v).setImageResource(paused ? R.drawable.icon_play : R.drawable.icon_pause);
        });

        if (MainActivity.DEBUG_MODE && logView.isSaveToFile()) pauseButton.callOnClick();

        toolbarView.findViewById(R.id.BTExport).setOnClickListener((v) -> {
            File exported = LogManager.exportToPublicDocument();
            if (exported != null) {
                AppUtils.showToast(requireContext(), getString(R.string.logs_exported_to) + " " + exported.getPath());
            }
        });
        bottomPanel.addView(toolbarView);

        reloadHistory();
    }

    @Override
    public void onResume() {
        super.onResume();
        ProcessHelper.addDebugCallback(this);
    }

    @Override
    public void onPause() {
        ProcessHelper.removeDebugCallback(this);
        super.onPause();
    }

    private void reloadHistory() {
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
