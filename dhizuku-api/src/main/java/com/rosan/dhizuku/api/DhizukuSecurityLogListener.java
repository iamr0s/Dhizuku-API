package com.rosan.dhizuku.api;

import android.app.admin.SecurityLog;
import android.os.Build;
import android.os.Bundle;

import com.rosan.dhizuku.aidl.IDhizukuSecurityLogListener;
import com.rosan.dhizuku.shared.DhizukuVariables;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Receives security log events forwarded by the Dhizuku Server.
 * <p>
 * Security logs are retrieved by the server and pushed to every registered
 * listener, because retrieving them consumes the batch. Large batches are
 * delivered in several calls.
 */
public abstract class DhizukuSecurityLogListener extends IDhizukuSecurityLogListener.Stub {
    /**
     * @param events a batch of security log events, never empty.
     */
    public abstract void onSecurityLogsAvailable(List<SecurityLog.SecurityEvent> events);

    @Override
    /**
     * {@inheritDoc}
     */
    public final void onSecurityLogsAvailable(Bundle bundle) {
        List<SecurityLog.SecurityEvent> events = unpack(bundle);
        if (!events.isEmpty()) onSecurityLogsAvailable(events);
    }

    static List<SecurityLog.SecurityEvent> unpack(Bundle bundle) {
        if (bundle == null) return Collections.emptyList();
        bundle.setClassLoader(SecurityLog.SecurityEvent.class.getClassLoader());
        ArrayList<SecurityLog.SecurityEvent> events;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            events = bundle.getParcelableArrayList(
                    DhizukuVariables.PARAM_SECURITY_LOG_EVENTS, SecurityLog.SecurityEvent.class);
        } else {
            events = bundle.getParcelableArrayList(DhizukuVariables.PARAM_SECURITY_LOG_EVENTS);
        }
        return events != null ? events : Collections.emptyList();
    }
}
