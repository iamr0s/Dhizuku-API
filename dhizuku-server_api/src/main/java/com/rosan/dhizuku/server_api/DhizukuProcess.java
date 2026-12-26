package com.rosan.dhizuku.server_api;

import android.annotation.SuppressLint;
import android.content.Context;

import com.rosan.app_process.AppProcess;

/**
 * Application process wrapper for user services.
 */
public class DhizukuProcess extends AppProcess.None {
    private DhizukuProcess() {
        init();
    }

    /**
     * Get the application context.
     */
    public Context getContext() {
        return this.mContext;
    }

    @SuppressLint("StaticFieldLeak")
    private static final DhizukuProcess mInstance = new DhizukuProcess();

    /**
     * Get the current process instance.
     */
    public static DhizukuProcess get() {
        return mInstance;
    }
}
