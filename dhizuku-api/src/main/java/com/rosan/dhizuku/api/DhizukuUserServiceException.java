package com.rosan.dhizuku.api;

import android.content.ComponentName;

/**
 * A user service failed to start, delivered through the future returned by
 * {@link Dhizuku#bindUserServiceAsync(DhizukuUserServiceArgs, android.content.ServiceConnection, long)}.
 */
public class DhizukuUserServiceException extends RuntimeException {
    private final ComponentName componentName;

    private final int reason;

    /**
     * Create an exception for a failed user service binding.
     */
    public DhizukuUserServiceException(ComponentName componentName, int reason, Throwable cause) {
        super("User service " + componentName + " failed: " + DhizukuUserServiceError.toString(reason), cause);
        this.componentName = componentName;
        this.reason = reason;
    }

    /**
     * @return the service that failed.
     */
    public ComponentName getComponentName() {
        return componentName;
    }

    /**
     * @return one of the constants in {@link DhizukuUserServiceError}.
     */
    public int getReason() {
        return reason;
    }
}
