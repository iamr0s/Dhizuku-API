package com.rosan.dhizuku.server_api;

import android.app.admin.DevicePolicyManager;
import android.app.admin.SecurityLog;
import android.content.ComponentName;
import android.content.Context;
import android.os.Bundle;
import android.os.IBinder;
import android.os.RemoteException;
import android.os.TransactionTooLargeException;
import android.util.Log;

import com.rosan.dhizuku.aidl.IDhizukuSecurityLogListener;
import com.rosan.dhizuku.shared.DhizukuVariables;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Security logging state and listener registry.
 * <p>
 * Logging is reference counted by client uid: it is enabled while at least one
 * application has requested it. The Dhizuku Server app should call
 * {@link #notifySecurityLogsAvailable(Context, ComponentName)} from its
 * {@code DeviceAdminReceiver.onSecurityLogsAvailable}; the batch is retrieved
 * once and pushed to every registered listener, because retrieving it consumes it.
 */
public final class SecurityLogging {
    private static final String TAG = "SecurityLogging";

    private static final int CHUNK_SIZE = 100;

    private static final Object LOCK = new Object();

    private static final class Entry {
        final int uid;
        final IBinder binder;
        final IDhizukuSecurityLogListener listener;
        final IBinder.DeathRecipient recipient;

        Entry(int uid, IBinder binder, IDhizukuSecurityLogListener listener,
              IBinder.DeathRecipient recipient) {
            this.uid = uid;
            this.binder = binder;
            this.listener = listener;
            this.recipient = recipient;
        }
    }

    /**
     * Keyed by binder: AIDL creates a new Proxy for every call, so the interface
     * instance cannot be used to deduplicate or remove registrations.
     */
    private static final Map<IBinder, Entry> LISTENERS = new LinkedHashMap<>();

    /** Uids that currently want security logging enabled. */
    private static final Set<Integer> ENABLED_UIDS = new LinkedHashSet<>();

    /** Whether this process turned logging on, so it may turn it off again. */
    private static boolean sEnabledByUs;

    private static Context sContext;

    private static ComponentName sAdmin;

    private SecurityLogging() {
    }

    private static void remember(Context context, ComponentName admin) {
        if (context != null) sContext = context.getApplicationContext();
        if (admin != null) sAdmin = admin;
    }

    /**
     * Register a listener for a client uid. Registering the same listener twice
     * is a no-op. Dead listeners are removed automatically, and a dead client's
     * logging request is dropped with it.
     */
    public static void addListener(Context context, ComponentName admin, int uid,
                                   IDhizukuSecurityLogListener listener) {
        remember(context, admin);
        if (listener == null) return;
        IBinder binder = listener.asBinder();
        if (binder == null) return;

        synchronized (LOCK) {
            if (LISTENERS.containsKey(binder)) return;
        }

        IBinder.DeathRecipient recipient = () -> remove(binder);
        try {
            binder.linkToDeath(recipient, 0);
        } catch (RemoteException ignored) {
            return;
        }

        synchronized (LOCK) {
            if (LISTENERS.containsKey(binder)) {
                try {
                    binder.unlinkToDeath(recipient, 0);
                } catch (RuntimeException ignored) {
                }
                return;
            }
            LISTENERS.put(binder, new Entry(uid, binder, listener, recipient));
        }
    }

    /**
     * Unregister a listener.
     */
    public static void removeListener(IDhizukuSecurityLogListener listener) {
        if (listener == null) return;
        IBinder binder = listener.asBinder();
        if (binder == null) return;
        remove(binder);
    }

    private static void remove(IBinder binder) {
        Entry entry;
        boolean dropEnabled;
        synchronized (LOCK) {
            entry = LISTENERS.remove(binder);
            if (entry == null) return;
            dropEnabled = true;
            for (Entry other : LISTENERS.values()) {
                if (other.uid == entry.uid) {
                    dropEnabled = false;
                    break;
                }
            }
            if (dropEnabled) ENABLED_UIDS.remove(entry.uid);
        }
        try {
            binder.unlinkToDeath(entry.recipient, 0);
        } catch (RuntimeException ignored) {
        }
        if (dropEnabled) applyEnabledState();
    }

    /**
     * Record a client's wish to enable or disable security logging and apply
     * the combined state.
     */
    public static void setEnabled(Context context, ComponentName admin, int uid, boolean enabled) {
        remember(context, admin);
        synchronized (LOCK) {
            if (enabled) ENABLED_UIDS.add(uid);
            else ENABLED_UIDS.remove(uid);
        }
        applyEnabledState();
    }

    private static void applyEnabledState() {
        Context context;
        ComponentName admin;
        boolean wantEnabled;
        synchronized (LOCK) {
            context = sContext;
            admin = sAdmin;
            wantEnabled = !ENABLED_UIDS.isEmpty();
            if (!wantEnabled && !sEnabledByUs) {
                return;
            }
        }
        if (context == null || admin == null) return;
        DevicePolicyManager manager =
                (DevicePolicyManager) context.getSystemService(Context.DEVICE_POLICY_SERVICE);
        if (manager == null) return;
        try {
            if (manager.isSecurityLoggingEnabled(admin) != wantEnabled) {
                manager.setSecurityLoggingEnabled(admin, wantEnabled);
            }
            synchronized (LOCK) {
                sEnabledByUs = wantEnabled;
            }
        } catch (SecurityException e) {
            Log.e(TAG, "failed to change security logging state", e);
            throw e;
        }
    }

    /**
     * Retrieve the available security logs and push them to every listener.
     * Called from {@code DeviceAdminReceiver.onSecurityLogsAvailable}.
     */
    public static void notifySecurityLogsAvailable(Context context, ComponentName admin) {
        remember(context, admin);
        DevicePolicyManager manager =
                (DevicePolicyManager) context.getSystemService(Context.DEVICE_POLICY_SERVICE);
        if (manager == null) return;
        List<SecurityLog.SecurityEvent> events;
        try {
            events = manager.retrieveSecurityLogs(admin);
        } catch (SecurityException e) {
            Log.e(TAG, "failed to retrieve security logs", e);
            return;
        }
        if (events == null || events.isEmpty()) return;

        List<Entry> entries;
        synchronized (LOCK) {
            entries = new ArrayList<>(LISTENERS.values());
        }
        if (entries.isEmpty()) {
            Log.w(TAG, "security logs retrieved but no listener is registered");
            return;
        }
        for (int from = 0; from < events.size(); from += CHUNK_SIZE) {
            int to = Math.min(from + CHUNK_SIZE, events.size());
            deliver(entries, events.subList(from, to));
        }
    }

    private static void deliver(List<Entry> entries, List<SecurityLog.SecurityEvent> events) {
        Bundle bundle = new Bundle();
        bundle.putParcelableArrayList(
                DhizukuVariables.PARAM_SECURITY_LOG_EVENTS, new ArrayList<>(events));
        for (Entry entry : entries) {
            try {
                entry.listener.onSecurityLogsAvailable(bundle);
            } catch (TransactionTooLargeException e) {
                if (events.size() <= 1) {
                    Log.e(TAG, "a single security log event is too large to deliver", e);
                } else {
                    int mid = events.size() / 2;
                    List<Entry> single = new ArrayList<>();
                    single.add(entry);
                    deliver(single, events.subList(0, mid));
                    deliver(single, events.subList(mid, events.size()));
                }
            } catch (RemoteException | RuntimeException ignored) {
                remove(entry.binder);
            }
        }
    }

    /**
     * Pack events into the bundle format listeners receive.
     */
    static Bundle pack(List<SecurityLog.SecurityEvent> events) {
        Bundle bundle = new Bundle();
        if (events != null) {
            bundle.putParcelableArrayList(
                    DhizukuVariables.PARAM_SECURITY_LOG_EVENTS, new ArrayList<>(events));
        }
        return bundle;
    }
}
