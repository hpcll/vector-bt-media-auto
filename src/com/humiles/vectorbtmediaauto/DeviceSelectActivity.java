package com.humiles.vectorbtmediaauto;

import android.Manifest;
import android.app.Activity;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.widget.CompoundButton;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.Switch;
import android.widget.TextView;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public final class DeviceSelectActivity extends Activity {
    private static final int REQ_BT_CONNECT = 1001;
    private static final String TITLE = "蓝牙媒体助手";
    private static final String BTN_REFRESH = "刷新已配对设备";
    private static final String BTN_CLEAR = "清除已选设备";
    private static final String STATUS_PERMISSION = "需要授予“附近设备/蓝牙连接”权限，才能读取已配对蓝牙设备。";
    private static final String STATUS_BT_UNAVAILABLE = "当前设备无法使用蓝牙适配器。";
    private static final String STATUS_NO_BONDED = "未找到已配对的蓝牙设备。";
    private static final String STATUS_TAP_TO_SELECT = "点击下面的设备，将其设为自动切换目标。";
    private static final String STATUS_SELECTED_PREFIX = "当前选择：";
    private static final String STATUS_SINGLE_DEVICE_ONLY = "当前版本仅支持选择 1 个蓝牙设备。";
    private static final String STATUS_DISABLED = "自动切换已关闭。";
    private static final String DEVICE_SELECTED_PREFIX = "[已选择] ";
    private static final String DEVICE_UNKNOWN = "未知设备";
    private static final String FOOTER = "开发者：胡九九\n版本：1.1.0";

    private final List<BluetoothDevice> devices = new ArrayList<>();

    private TextView statusView;
    private ArrayAdapter<String> adapter;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setTitle(TITLE);

        final LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        final int padding = dp(16);
        root.setPadding(padding, padding, padding, padding);

        statusView = new TextView(this);
        statusView.setTextSize(16f);
        root.addView(statusView, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));

        final Switch enableSwitch = new Switch(this);
        enableSwitch.setText("启用自动切换");
        enableSwitch.setChecked(readEnabled());
        enableSwitch.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                saveEnabled(isChecked);
                refreshDeviceList();
            }
        });
        root.addView(enableSwitch, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));

        final Button refreshButton = new Button(this);
        refreshButton.setText(BTN_REFRESH);
        refreshButton.setOnClickListener(v -> refreshDeviceList());
        root.addView(refreshButton, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));

        final Button clearButton = new Button(this);
        clearButton.setText(BTN_CLEAR);
        clearButton.setOnClickListener(v -> {
            saveTargetDevice(null);
            refreshDeviceList();
        });
        root.addView(clearButton, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));

        final ListView listView = new ListView(this);
        adapter = new ArrayAdapter<>(this, android.R.layout.simple_list_item_1, new ArrayList<>());
        listView.setAdapter(adapter);
        listView.setOnItemClickListener((parent, view, position, id) -> {
            if (position >= 0 && position < devices.size()) {
                saveTargetDevice(devices.get(position).getAddress());
                refreshDeviceList();
            }
        });
        root.addView(listView, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f));

        final TextView footerView = new TextView(this);
        footerView.setText(FOOTER);
        footerView.setTextSize(13f);
        footerView.setAlpha(0.75f);
        footerView.setPadding(0, dp(12), 0, 0);
        root.addView(footerView, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));

        setContentView(root);
        refreshDeviceList();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_BT_CONNECT) {
            refreshDeviceList();
        }
    }

    private void refreshDeviceList() {
        if (!hasBluetoothConnectPermission()) {
            requestBluetoothConnectPermission();
            statusView.setText(STATUS_PERMISSION);
            adapter.clear();
            devices.clear();
            return;
        }

        final BluetoothAdapter bluetoothAdapter = BluetoothAdapter.getDefaultAdapter();
        if (bluetoothAdapter == null) {
            statusView.setText(STATUS_BT_UNAVAILABLE);
            adapter.clear();
            devices.clear();
            return;
        }

        final Set<BluetoothDevice> bondedDevices = bluetoothAdapter.getBondedDevices();
        final String selected = readTargetDevice();
        final boolean enabled = readEnabled();

        devices.clear();
        adapter.clear();

        if (bondedDevices == null || bondedDevices.isEmpty()) {
            statusView.setText(STATUS_NO_BONDED);
            return;
        }

        for (BluetoothDevice device : bondedDevices) {
            devices.add(device);
            final boolean isSelected = selected != null
                    && selected.equalsIgnoreCase(device.getAddress());
            adapter.add(formatDevice(device, isSelected));
        }

        final StringBuilder status = new StringBuilder();
        if (!enabled) {
            status.append(STATUS_DISABLED).append('\n');
        }
        if (selected == null) {
            status.append(STATUS_TAP_TO_SELECT);
        } else {
            status.append(STATUS_SELECTED_PREFIX).append(formatSelectedSummary(selected));
        }
        status.append('\n').append(STATUS_SINGLE_DEVICE_ONLY);
        statusView.setText(status.toString());
    }

    private boolean hasBluetoothConnectPermission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            return true;
        }
        return checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)
                == PackageManager.PERMISSION_GRANTED;
    }

    private void requestBluetoothConnectPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            requestPermissions(new String[]{Manifest.permission.BLUETOOTH_CONNECT}, REQ_BT_CONNECT);
        }
    }

    private String formatDevice(BluetoothDevice device, boolean isSelected) {
        final StringBuilder builder = new StringBuilder();
        if (isSelected) {
            builder.append(DEVICE_SELECTED_PREFIX);
        }
        builder.append(device.getName() != null ? device.getName() : DEVICE_UNKNOWN);
        builder.append('\n');
        builder.append(device.getAddress());
        return builder.toString();
    }

    private String formatSelectedSummary(String selectedAddress) {
        for (BluetoothDevice device : devices) {
            if (selectedAddress.equalsIgnoreCase(device.getAddress())) {
                return device.getName() != null ? device.getName() : selectedAddress;
            }
        }
        return selectedAddress;
    }

    private void saveTargetDevice(String address) {
        final SharedPreferences prefs = getSharedPreferences(ModuleConfig.PREFS_NAME, Context.MODE_PRIVATE);
        prefs.edit().putString(ModuleConfig.PREF_TARGET_DEVICE, normalize(address)).apply();
        makePrefsWorldReadable();
    }

    private String readTargetDevice() {
        return getSharedPreferences(ModuleConfig.PREFS_NAME, Context.MODE_PRIVATE)
                .getString(ModuleConfig.PREF_TARGET_DEVICE, null);
    }

    private void saveEnabled(boolean enabled) {
        final SharedPreferences prefs = getSharedPreferences(ModuleConfig.PREFS_NAME, Context.MODE_PRIVATE);
        prefs.edit().putBoolean(ModuleConfig.PREF_ENABLED, enabled).apply();
        makePrefsWorldReadable();
    }

    private boolean readEnabled() {
        return getSharedPreferences(ModuleConfig.PREFS_NAME, Context.MODE_PRIVATE)
                .getBoolean(ModuleConfig.PREF_ENABLED, true);
    }

    private void makePrefsWorldReadable() {
        try {
            final File dataDir = getDataDir();
            final File prefsDir = new File(dataDir, "shared_prefs");
            final File prefsFile = new File(prefsDir, ModuleConfig.PREFS_NAME + ".xml");

            dataDir.setExecutable(true, false);
            dataDir.setReadable(true, false);
            prefsDir.setExecutable(true, false);
            prefsDir.setReadable(true, false);
            prefsFile.setReadable(true, false);
        } catch (Throwable ignored) {
        }
    }

    private static String normalize(String address) {
        return address == null ? null : address.trim().toUpperCase(Locale.US);
    }

    private int dp(int value) {
        final float density = getResources().getDisplayMetrics().density;
        return (int) (value * density);
    }
}
