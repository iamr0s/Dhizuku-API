package com.rosan.dhizuku.server_api;

import android.app.admin.DeviceAdminReceiver;
import android.content.Context;
import android.net.Uri;
import android.os.IBinder;
import android.os.ParcelFileDescriptor;
import android.os.RemoteException;
import android.util.Log;

import com.rosan.dhizuku.aidl.IDhizukuBugreportListener;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Registry of bugreport listeners that are provided by clients.
 * <p>
 * The Dhizuku Server app should call {@link #notifyBugreportShared(Context, String, Uri)},
 * {@link #notifyBugreportFailed(int)} and {@link #notifyBugreportSharingDeclined()}
 * from its {@code DeviceAdminReceiver} bugreport callbacks. Results are delivered
 * only to listeners of the application that requested the bugreport.
 */
public final class BugreportListeners {
    private static final String TAG = "BugreportListeners";

    private static final Object LOCK = new Object();

    private static final class Entry {
        final int uid;
        final IBinder binder;
        final IDhizukuBugreportListener listener;
        final IBinder.DeathRecipient recipient;

        Entry(int uid, IBinder binder, IDhizukuBugreportListener listener,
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

    /** Uid that requested the bugreport currently being collected, or -1. */
    private static int sPendingUid = -1;

    private BugreportListeners() {
    }

    /**
     * Register a listener for a client uid. Registering the same listener twice
     * is a no-op. Dead listeners are removed automatically.
     */
    public static void add(int uid, IDhizukuBugreportListener listener) {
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
    public static void remove(IDhizukuBugreportListener listener) {
        if (listener == null) return;
        IBinder binder = listener.asBinder();
        if (binder == null) return;
        remove(binder);
    }

    private static void remove(IBinder binder) {
        Entry entry;
        synchronized (LOCK) {
            entry = LISTENERS.remove(binder);
        }
        if (entry == null) return;
        try {
            binder.unlinkToDeath(entry.recipient, 0);
        } catch (RuntimeException ignored) {
        }
    }

    /**
     * Remember which uid requested the bugreport that is now being collected.
     * Called by {@link DhizukuService} when the request is accepted.
     */
    static void setPendingUid(int uid) {
        synchronized (LOCK) {
            sPendingUid = uid;
        }
    }

    static void clearPendingUid(int uid) {
        synchronized (LOCK) {
            if (sPendingUid == uid) sPendingUid = -1;
        }
    }

    private static List<Entry> takePendingListeners() {
        synchronized (LOCK) {
            int uid = sPendingUid;
            sPendingUid = -1;
            List<Entry> result = new ArrayList<>();
            if (uid < 0) return result;
            for (Entry entry : LISTENERS.values()) {
                if (entry.uid == uid) result.add(entry);
            }
            return result;
        }
    }

    /**
     * Forward {@code DeviceAdminReceiver.onBugreportShared} to the requesting
     * application's listeners. Each listener receives its own duplicated file
     * descriptor and owns it.
     */
    public static void notifyBugreportShared(Context context, String hash, Uri uri) {
        List<Entry> entries = takePendingListeners();
        if (entries.isEmpty()) {
            Log.w(TAG, "bugreport shared but no listener is waiting for it");
            return;
        }
        ParcelFileDescriptor fd = null;
        try {
            fd = context.getContentResolver().openFileDescriptor(uri, "r");
        } catch (Exception e) {
            Log.e(TAG, "failed to open the bugreport file", e);
        }
        if (fd == null) {
            deliverFailed(entries, DeviceAdminReceiver.BUGREPORT_FAILURE_FILE_NO_LONGER_AVAILABLE);
            return;
        }
        try {
            for (Entry entry : entries) {
                ParcelFileDescriptor dup = null;
                try {
                    dup = fd.dup();
                    entry.listener.onBugreportShared(hash, dup);
                    dup = null;
                } catch (IOException | RemoteException | RuntimeException e) {
                    Log.e(TAG, "failed to deliver the bugreport", e);
                    remove(entry.binder);
                } finally {
                    closeQuietly(dup);
                }
            }
        } finally {
            closeQuietly(fd);
        }
    }

    /**
     * Forward {@code DeviceAdminReceiver.onBugreportFailed} to the requesting
     * application's listeners.
     */
    public static void notifyBugreportFailed(int reason) {
        deliverFailed(takePendingListeners(), reason);
    }

    /**
     * Forward {@code DeviceAdminReceiver.onBugreportSharingDeclined} to the
     * requesting application's listeners.
     */
    public static void notifyBugreportSharingDeclined() {
        for (Entry entry : takePendingListeners()) {
            try {
                entry.listener.onBugreportSharingDeclined();
            } catch (RemoteException | RuntimeException ignored) {
                remove(entry.binder);
            }
        }
    }

    private static void deliverFailed(List<Entry> entries, int reason) {
        for (Entry entry : entries) {
            try {
                entry.listener.onBugreportFailed(reason);
            } catch (RemoteException | RuntimeException ignored) {
                remove(entry.binder);
            }
        }
    }

    private static void closeQuietly(ParcelFileDescriptor fd) {
        if (fd == null) return;
        try {
            fd.close();
        } catch (IOException ignored) {
        }
    }
}
