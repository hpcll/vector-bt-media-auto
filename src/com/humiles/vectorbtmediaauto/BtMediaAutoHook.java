package com.humiles.vectorbtmediaauto;

import android.app.KeyguardManager;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.os.PowerManager;
import android.text.TextUtils;
import android.util.Log;

import java.lang.reflect.Method;
import java.util.List;
import java.util.Locale;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.XSharedPreferences;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

public final class BtMediaAutoHook implements IXposedHookLoadPackage {
    private static final String TAG = "VectorBtMediaAuto";
    private static final String TARGET_PACKAGE = "com.android.bluetooth";
    private static final String A2DP_SERVICE_CLASS = "com.android.bluetooth.a2dp.A2dpService";
    private static final String ADAPTER_SERVICE_CLASS = "com.android.bluetooth.btservice.AdapterService";
    private static final String DISALLOW_RECONNECT_PROP = "persist.vendor.bt.a2dp.disallow_reconnectlist";
    private static final int POLICY_ALLOWED = 100;
    private static final int POLICY_FORBIDDEN = 0;
    private static final long TOGGLE_DEBOUNCE_MS = 1500L;

    private static final Object LOCK = new Object();

    private static volatile Object sA2dpService;
    private static volatile ClassLoader sBluetoothClassLoader;
    private static volatile Context sContext;
    private static volatile BroadcastReceiver sScreenReceiver;
    private static volatile boolean sReceiverRegistered;
    private static volatile String sLastDeviceAddress;
    private static volatile long sLastToggleAt;

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) throws Throwable {
        if (!TARGET_PACKAGE.equals(lpparam.packageName)) {
            return;
        }

        log("loaded package=" + lpparam.packageName + " process=" + lpparam.processName);
        sBluetoothClassLoader = lpparam.classLoader;

        final Class<?> a2dpServiceClass = XposedHelpers.findClass(A2DP_SERVICE_CLASS, lpparam.classLoader);
        final Class<?> adapterServiceClass = XposedHelpers.findClass(ADAPTER_SERVICE_CLASS, lpparam.classLoader);

        XposedBridge.hookAllMethods(adapterServiceClass, "getAdapterService", new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                if (param.result instanceof Context) {
                    installHooks((Context) param.result, null, "adapter/getAdapterService");
                }
            }
        });

        XposedBridge.hookAllMethods(a2dpServiceClass, "getA2dpService", new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                if (param.result instanceof Context) {
                    installHooks((Context) param.result, param.result, "a2dp/getA2dpService");
                }
            }
        });

        XposedBridge.hookAllMethods(adapterServiceClass, "onCreate", new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                if (!(param.thisObject instanceof Context)) {
                    log("AdapterService.onCreate: thisObject is not a Context");
                    return;
                }
                installHooks((Context) param.thisObject, null, "adapter/onCreate");
            }
        });

        XposedBridge.hookAllMethods(adapterServiceClass, "start", new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                if (!(param.thisObject instanceof Context)) {
                    log("AdapterService.start: thisObject is not a Context");
                    return;
                }
                installHooks((Context) param.thisObject, null, "adapter/start");
            }
        });

        XposedBridge.hookAllMethods(a2dpServiceClass, "onCreate", new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                if (!(param.thisObject instanceof Context)) {
                    log("A2dpService.onCreate: thisObject is not a Context");
                    return;
                }
                installHooks((Context) param.thisObject, param.thisObject, "onCreate");
            }
        });

        XposedBridge.hookAllMethods(a2dpServiceClass, "start", new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                if (!(param.thisObject instanceof Context)) {
                    log("A2dpService.start: thisObject is not a Context");
                    return;
                }
                installHooks((Context) param.thisObject, param.thisObject, "start");
            }
        });

        XposedBridge.hookAllMethods(a2dpServiceClass, "cleanup", new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) {
                teardownHooks("cleanup");
            }
        });

        tryInstallFromSingletons(adapterServiceClass, a2dpServiceClass);
    }

    private static void installHooks(Context context, Object a2dpService, String reason) {
        synchronized (LOCK) {
            sContext = context;
            if (a2dpService != null) {
                sA2dpService = a2dpService;
            } else {
                sA2dpService = resolveA2dpService();
            }
            sLastDeviceAddress = readLastDeviceAddress(context);

            if (sReceiverRegistered) {
                log("installHooks: receiver already registered reason=" + reason);
                syncWithCurrentState("refresh/" + reason);
                return;
            }

            sScreenReceiver = new BroadcastReceiver() {
                @Override
                public void onReceive(Context receiverContext, Intent intent) {
                    final String action = intent != null ? intent.getAction() : null;
                    log("broadcast action=" + action);
                    if (Intent.ACTION_SCREEN_OFF.equals(action)) {
                        applyDesiredPolicy(true, "screen_off");
                    } else if (Intent.ACTION_USER_PRESENT.equals(action)) {
                        applyDesiredPolicy(false, "user_present");
                    } else if (Intent.ACTION_SCREEN_ON.equals(action)) {
                        syncWithCurrentState("screen_on");
                    }
                }
            };

            final IntentFilter filter = new IntentFilter();
            filter.addAction(Intent.ACTION_SCREEN_OFF);
            filter.addAction(Intent.ACTION_SCREEN_ON);
            filter.addAction(Intent.ACTION_USER_PRESENT);
            context.registerReceiver(sScreenReceiver, filter);
            sReceiverRegistered = true;
            log("installHooks: receiver registered reason=" + reason);
            log("installHooks: lastConfiguredTarget=" + readConfiguredTargetDevice());
            log("installHooks: a2dpServiceResolved=" + (sA2dpService != null));
        }

        syncWithCurrentState("install/" + reason);
    }

    private static void tryInstallFromSingletons(Class<?> adapterServiceClass, Class<?> a2dpServiceClass) {
        try {
            final Object adapterService = XposedHelpers.callStaticMethod(adapterServiceClass, "getAdapterService");
            if (adapterService instanceof Context) {
                installHooks((Context) adapterService, null, "handleLoadPackage/adapterSingleton");
                return;
            }
        } catch (Throwable t) {
            log("tryInstallFromSingletons: adapter singleton unavailable " + t);
        }

        try {
            final Object a2dpService = XposedHelpers.callStaticMethod(a2dpServiceClass, "getA2dpService");
            if (a2dpService instanceof Context) {
                installHooks((Context) a2dpService, a2dpService, "handleLoadPackage/a2dpSingleton");
            }
        } catch (Throwable t) {
            log("tryInstallFromSingletons: a2dp singleton unavailable " + t);
        }
    }

    private static void teardownHooks(String reason) {
        synchronized (LOCK) {
            if (sReceiverRegistered && sContext != null && sScreenReceiver != null) {
                try {
                    sContext.unregisterReceiver(sScreenReceiver);
                    log("teardownHooks: receiver unregistered reason=" + reason);
                } catch (Throwable t) {
                    log("teardownHooks: unregister failed " + t);
                }
            }
            sReceiverRegistered = false;
            sScreenReceiver = null;
            sA2dpService = null;
        }
    }

    private static void syncWithCurrentState(String reason) {
        final Context context = sContext;
        if (context == null) {
            log("syncWithCurrentState: context is null");
            return;
        }

        final PowerManager powerManager =
                (PowerManager) context.getSystemService(Context.POWER_SERVICE);
        final KeyguardManager keyguardManager =
                (KeyguardManager) context.getSystemService(Context.KEYGUARD_SERVICE);

        final boolean interactive = powerManager != null && powerManager.isInteractive();
        final boolean locked = keyguardManager != null && keyguardManager.isKeyguardLocked();
        final boolean shouldEnableMediaAudio = !interactive || locked;

        log("syncWithCurrentState: reason=" + reason
                + " interactive=" + interactive
                + " locked=" + locked
                + " enable=" + shouldEnableMediaAudio);

        applyDesiredPolicy(shouldEnableMediaAudio, reason + "/sync");
    }

    private static void applyDesiredPolicy(boolean enableMediaAudio, String reason) {
        final long now = System.currentTimeMillis();
        if (now - sLastToggleAt < TOGGLE_DEBOUNCE_MS) {
            log("applyDesiredPolicy: debounced reason=" + reason);
            return;
        }
        sLastToggleAt = now;

        final Object a2dpService = sA2dpService;
        final Object service = a2dpService != null ? a2dpService : resolveA2dpService();
        if (service == null) {
            log("applyDesiredPolicy: a2dpService is null");
            return;
        }
        sA2dpService = service;

        final BluetoothDevice device = resolveTargetDevice(service);
        if (device == null) {
            log("applyDesiredPolicy: no target device reason=" + reason);
            return;
        }

        rememberLastDevice(device.getAddress());
        updateDisallowReconnectList(device.getAddress(), !enableMediaAudio);

        final int targetPolicy = enableMediaAudio ? POLICY_ALLOWED : POLICY_FORBIDDEN;
        try {
            final Object result = XposedHelpers.callMethod(
                    service, "setConnectionPolicy", device, Integer.valueOf(targetPolicy));
            log("setConnectionPolicy address=" + device.getAddress()
                    + " policy=" + targetPolicy + " result=" + result
                    + " reason=" + reason);
        } catch (Throwable t) {
            log("setConnectionPolicy failed reason=" + reason + " error=" + t);
            return;
        }

        try {
            if (enableMediaAudio) {
                final Object connectResult = XposedHelpers.callMethod(service, "connect", device);
                log("connect address=" + device.getAddress() + " result=" + connectResult);
            } else {
                final Object disconnectResult = XposedHelpers.callMethod(service, "disconnect", device);
                log("disconnect address=" + device.getAddress() + " result=" + disconnectResult);
            }
        } catch (Throwable t) {
            log("connect/disconnect failed reason=" + reason + " error=" + t);
        }
    }

    private static BluetoothDevice resolveTargetDevice(Object a2dpService) {
        final String configuredAddress = readConfiguredTargetDevice();
        if (!TextUtils.isEmpty(configuredAddress)) {
            try {
                final BluetoothDevice configured =
                        BluetoothAdapter.getDefaultAdapter().getRemoteDevice(configuredAddress);
                log("resolveTargetDevice: using configured address=" + configuredAddress);
                return configured;
            } catch (Throwable t) {
                log("resolveTargetDevice: configured device invalid " + t);
            }
        }

        try {
            final Object active = XposedHelpers.callMethod(a2dpService, "getActiveDevice");
            if (active instanceof BluetoothDevice) {
                return (BluetoothDevice) active;
            }
        } catch (Throwable t) {
            log("resolveTargetDevice: getActiveDevice failed " + t);
        }

        try {
            final Object connected = XposedHelpers.callMethod(a2dpService, "getConnectedDevices");
            if (connected instanceof List) {
                final List<?> devices = (List<?>) connected;
                if (!devices.isEmpty() && devices.get(0) instanceof BluetoothDevice) {
                    return (BluetoothDevice) devices.get(0);
                }
            }
        } catch (Throwable t) {
            log("resolveTargetDevice: getConnectedDevices failed " + t);
        }

        if (!TextUtils.isEmpty(sLastDeviceAddress)) {
            try {
                return BluetoothAdapter.getDefaultAdapter().getRemoteDevice(sLastDeviceAddress);
            } catch (Throwable t) {
                log("resolveTargetDevice: getRemoteDevice failed " + t);
            }
        }

        return null;
    }

    private static Object resolveA2dpService() {
        final ClassLoader classLoader = sBluetoothClassLoader;
        if (classLoader == null) {
            log("resolveA2dpService: classLoader is null");
            return null;
        }

        try {
            final Class<?> a2dpServiceClass = XposedHelpers.findClass(A2DP_SERVICE_CLASS, classLoader);
            final Object service = XposedHelpers.callStaticMethod(a2dpServiceClass, "getA2dpService");
            if (service != null) {
                log("resolveA2dpService: got singleton instance");
            }
            return service;
        } catch (Throwable t) {
            log("resolveA2dpService failed " + t);
            return null;
        }
    }

    private static void rememberLastDevice(String address) {
        if (TextUtils.isEmpty(address) || sContext == null) {
            return;
        }
        sLastDeviceAddress = address.toUpperCase(Locale.US);
        final SharedPreferences prefs =
                sContext.getSharedPreferences(ModuleConfig.PREFS_NAME, Context.MODE_PRIVATE);
        prefs.edit().putString(ModuleConfig.PREF_LAST_DEVICE, sLastDeviceAddress).apply();
    }

    private static String readLastDeviceAddress(Context context) {
        return context.getSharedPreferences(ModuleConfig.PREFS_NAME, Context.MODE_PRIVATE)
                .getString(ModuleConfig.PREF_LAST_DEVICE, null);
    }

    private static String readConfiguredTargetDevice() {
        try {
            final XSharedPreferences prefs =
                    new XSharedPreferences(ModuleConfig.MODULE_PACKAGE, ModuleConfig.PREFS_NAME);
            prefs.reload();
            final String address = prefs.getString(ModuleConfig.PREF_TARGET_DEVICE, null);
            return TextUtils.isEmpty(address) ? null : address.toUpperCase(Locale.US);
        } catch (Throwable t) {
            log("readConfiguredTargetDevice failed " + t);
            return null;
        }
    }

    private static void updateDisallowReconnectList(String address, boolean disableMediaAudio) {
        if (TextUtils.isEmpty(address)) {
            return;
        }

        try {
            final Class<?> sp = Class.forName("android.os.SystemProperties");
            final Method getMethod = sp.getDeclaredMethod("get", String.class, String.class);
            final Method setMethod = sp.getDeclaredMethod("set", String.class, String.class);
            getMethod.setAccessible(true);
            setMethod.setAccessible(true);

            final String normalized = address.toLowerCase(Locale.US);
            final String current = (String) getMethod.invoke(null, DISALLOW_RECONNECT_PROP, "");
            final String updated = mutateAddressList(current, normalized, disableMediaAudio);
            if (!TextUtils.equals(current, updated)) {
                setMethod.invoke(null, DISALLOW_RECONNECT_PROP, updated);
                log("updateDisallowReconnectList address=" + normalized + " value=" + updated);
            }
        } catch (Throwable t) {
            log("updateDisallowReconnectList failed " + t);
        }
    }

    private static String mutateAddressList(String current, String address, boolean shouldContain) {
        final StringBuilder out = new StringBuilder();
        boolean found = false;

        if (!TextUtils.isEmpty(current)) {
            final String[] parts = current.split(";");
            for (String part : parts) {
                final String item = part.trim().toLowerCase(Locale.US);
                if (TextUtils.isEmpty(item)) {
                    continue;
                }
                if (item.equals(address)) {
                    found = true;
                    if (!shouldContain) {
                        continue;
                    }
                }
                if (out.length() > 0) {
                    out.append(';');
                }
                out.append(item);
            }
        }

        if (shouldContain && !found) {
            if (out.length() > 0) {
                out.append(';');
            }
            out.append(address);
        }

        if (out.length() > 0) {
            out.append(';');
        }
        return out.toString();
    }

    private static void log(String message) {
        final String line = TAG + ": " + message;
        Log.d(TAG, message);
        XposedBridge.log(line);
    }
}
