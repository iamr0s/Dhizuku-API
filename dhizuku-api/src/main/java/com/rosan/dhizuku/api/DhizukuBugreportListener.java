package com.rosan.dhizuku.api;

import android.app.admin.DeviceAdminReceiver;
import android.os.ParcelFileDescriptor;

import com.rosan.dhizuku.aidl.IDhizukuBugreportListener;

/**
 * Receives the result of {@link Dhizuku#requestBugreport()}.
 * <p>
 * Bugreport callbacks are only delivered to the device owner (Dhizuku Server)
 * itself. This listener receives the forwarded result, and only for bugreports
 * requested by your own application.
 */
public abstract class DhizukuBugreportListener extends IDhizukuBugreportListener.Stub {
    /**
     * @param hash SHA-256 hash of the bugreport file.
     * @param fd read-only file descriptor of the bugreport. The receiver owns it
     * and must close it.
     */
    public abstract void onBugreportShared(String hash, ParcelFileDescriptor fd);

    /**
     * @param reason one of the {@code BUGREPORT_FAILURE_*} constants in
     * {@link DeviceAdminReceiver}.
     */
    public abstract void onBugreportFailed(int reason);

    /**
     * The user declined to share the bugreport.
     */
    public abstract void onBugreportSharingDeclined();
}
