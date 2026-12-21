package com.winlator.display;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.res.ColorStateList;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkInfo;
import android.os.BatteryManager;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.winlator.R;

import java.text.SimpleDateFormat;
import java.util.Locale;
import java.util.Timer;
import java.util.TimerTask;
import java.util.TimeZone;

/**
 * 任务栏右侧状态浮层：展示当前时区的时间、日期，以及网络、蓝牙、电池状态。
 * 浮层不拦截触摸事件；状态刷新与容器来宾进程无关。
 */
public class TaskbarStatusHud extends LinearLayout {
    private final ConnectivityManager connectivityManager;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ConnectivityManager.NetworkCallback networkCallback = new ConnectivityManager.NetworkCallback() {
        @Override
        public void onAvailable(Network network) {
            networkConnected = true;
            postRefresh();
        }

        @Override
        public void onLost(Network network) {
            networkConnected = false;
            postRefresh();
        }
    };
    private final BroadcastReceiver batteryReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            applyBatteryIntent(intent);
            refresh();
        }
    };

    private final ImageView networkIcon;
    private final ImageView bluetoothIcon;
    private final ImageView batteryIcon;
    private final TextView batteryText;
    private final TextView timeText;
    private final TextView dateText;
    private final int primaryColor;
    private final int secondaryColor;
    private final int inactiveColor;

    private BluetoothAdapter bluetoothAdapter;
    private Timer clockTimer;
    private boolean started;
    private boolean networkConnected;
    private boolean bluetoothAvailable;
    private boolean bluetoothEnabled;
    private int batteryLevel = -1;
    private boolean charging;

    public TaskbarStatusHud(Context context, boolean dark) {
        super(context);
        setOrientation(HORIZONTAL);
        setGravity(Gravity.CENTER_VERTICAL);
        setClickable(false);
        setFocusable(false);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);

        View contentView = LayoutInflater.from(context).inflate(R.layout.taskbar_status_hud, this, false);
        addView(contentView);
        networkIcon = contentView.findViewById(R.id.NetworkIcon);
        bluetoothIcon = contentView.findViewById(R.id.BluetoothIcon);
        batteryIcon = contentView.findViewById(R.id.BatteryIcon);
        batteryText = contentView.findViewById(R.id.BatteryText);
        timeText = contentView.findViewById(R.id.TimeText);
        dateText = contentView.findViewById(R.id.DateText);

        if (dark) {
            primaryColor = 0xFFFFFFFF;
            secondaryColor = 0xB3FFFFFF;
            inactiveColor = 0x99FFFFFF;
            setBackgroundResource(R.drawable.taskbar_status_background);
        }
        else {
            primaryColor = 0xFF212121;
            secondaryColor = 0xFF666666;
            inactiveColor = 0x99666666;
            setBackgroundResource(R.drawable.taskbar_status_background_light);
        }

        timeText.setTextColor(primaryColor);
        dateText.setTextColor(secondaryColor);
        batteryText.setTextColor(primaryColor);

        connectivityManager = (ConnectivityManager)context.getSystemService(Context.CONNECTIVITY_SERVICE);
        try {
            BluetoothManager bluetoothManager = (BluetoothManager)context.getSystemService(Context.BLUETOOTH_SERVICE);
            bluetoothAdapter = bluetoothManager != null ? bluetoothManager.getAdapter() : null;
            bluetoothAvailable = bluetoothAdapter != null;
        }
        catch (SecurityException e) {
            bluetoothAdapter = null;
            bluetoothAvailable = false;
        }
    }

    public static FrameLayout.LayoutParams defaultLayoutParams() {
        return new FrameLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT,
                Gravity.END | Gravity.BOTTOM);
    }

    public void start() {
        if (started) return;
        started = true;

        try {
            connectivityManager.registerDefaultNetworkCallback(networkCallback);
        }
        catch (SecurityException | IllegalStateException e) {
            networkConnected = false;
        }

        IntentFilter batteryFilter = new IntentFilter(Intent.ACTION_BATTERY_CHANGED);
        context().registerReceiver(batteryReceiver, batteryFilter);
        applyBatteryIntent(context().registerReceiver(null, batteryFilter));

        clockTimer = new Timer("taskbar-status-clock");
        clockTimer.scheduleAtFixedRate(new TimerTask() {
            @Override
            public void run() {
                handler.post(TaskbarStatusHud.this::updateClock);
            }
        }, 0, 30_000);

        refresh();
    }

    public void stop() {
        if (!started) return;
        started = false;

        if (clockTimer != null) {
            clockTimer.cancel();
            clockTimer = null;
        }
        try {
            connectivityManager.unregisterNetworkCallback(networkCallback);
        }
        catch (IllegalArgumentException ignored) {}
        try {
            context().unregisterReceiver(batteryReceiver);
        }
        catch (IllegalArgumentException ignored) {}
    }

    private Context context() {
        return getContext();
    }

    private void postRefresh() {
        handler.post(this::refresh);
    }

    private void refresh() {
        updateNetwork();
        updateBluetooth();
        updateBattery();
        updateClock();
    }

    private void updateNetwork() {
        NetworkInfo info = connectivityManager.getActiveNetworkInfo();
        networkConnected = info != null && info.isConnectedOrConnecting();
        networkIcon.setImageResource(networkConnected ? R.drawable.icon_status_wifi : R.drawable.icon_status_wifi_off);
        tintIcon(networkIcon, networkConnected);
        networkIcon.setContentDescription(context().getString(R.string.network_status));
    }

    private void updateBluetooth() {
        if (!bluetoothAvailable) {
            bluetoothIcon.setVisibility(GONE);
            return;
        }
        try {
            bluetoothEnabled = bluetoothAdapter.isEnabled();
        }
        catch (SecurityException e) {
            bluetoothAvailable = false;
            bluetoothIcon.setVisibility(GONE);
            return;
        }
        bluetoothIcon.setVisibility(VISIBLE);
        bluetoothIcon.setImageResource(bluetoothEnabled ? R.drawable.icon_status_bluetooth : R.drawable.icon_status_bluetooth_off);
        tintIcon(bluetoothIcon, bluetoothEnabled);
        bluetoothIcon.setContentDescription(context().getString(R.string.bluetooth_status));
    }

    private void updateBattery() {
        if (batteryLevel < 0) {
            batteryIcon.setVisibility(GONE);
            batteryText.setVisibility(GONE);
            return;
        }
        batteryIcon.setVisibility(VISIBLE);
        batteryText.setVisibility(VISIBLE);
        batteryIcon.setImageResource(charging ? R.drawable.icon_status_battery_charging : R.drawable.icon_status_battery);
        tintIcon(batteryIcon, true);
        batteryText.setText(batteryLevel + "%");
    }

    private void tintIcon(ImageView icon, boolean active) {
        icon.setImageTintList(ColorStateList.valueOf(active ? primaryColor : inactiveColor));
    }

    private void applyBatteryIntent(Intent intent) {
        if (intent == null) return;
        int level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
        int scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1);
        int plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0);
        charging = plugged != 0;
        batteryLevel = scale > 0 && level >= 0 ? Math.round((float)level / scale * 100) : -1;
    }

    private void updateClock() {
        Locale locale = Locale.getDefault();
        long now = System.currentTimeMillis();
        SimpleDateFormat timeFormat = new SimpleDateFormat("HH:mm", locale);
        SimpleDateFormat dateFormat = new SimpleDateFormat("yyyy/M/d", locale);
        String zoneLabel = TimeZone.getDefault().getDisplayName(false, TimeZone.SHORT, locale);
        timeText.setText(timeFormat.format(now));
        dateText.setText(dateFormat.format(now) + "  " + zoneLabel);
    }
}
