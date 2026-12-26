package com.rosan.dhizuku.api;

import android.app.admin.DeviceAdminReceiver;

/**
 * A bugreport request failed, delivered through the future returned by
 * {@link Dhizuku#requestBugreportAsync()}.
 */
public class DhizukuBugreportException extends RuntimeException {
    private final int reason;

    private final boolean sharingDeclined;

    /**
     * Create an exception for a failed bugreport collection.
     */
    public DhizukuBugreportException(int reason) {
        super("Bugreport failed: " + reason);
        this.reason = reason;
        this.sharingDeclined = false;
    }

    /**
     * Create an exception for a declined bugreport sharing.
     */
    public DhizukuBugreportException(boolean sharingDeclined) {
        super("Bugreport sharing was declined by the user");
        this.reason = -1;
        this.sharingDeclined = sharingDeclined;
    }

    /**
     * @return one of the {@code BUGREPORT_FAILURE_*} constants in
     * {@link DeviceAdminReceiver}, or -1 when sharing was declined.
     */
    public int getReason() {
        return reason;
    }

    /**
     * @return true when the user declined to share the bugreport.
     */
    public boolean isSharingDeclined() {
        return sharingDeclined;
    }
}
