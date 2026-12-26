package com.rosan.dhizuku.api;

import android.os.RemoteException;

import com.rosan.dhizuku.aidl.IDhizukuRequestPermissionListener;

/**
 * Listener for the result of a permission request.
 */
public abstract class DhizukuRequestPermissionListener extends IDhizukuRequestPermissionListener.Stub {
    /**
     * Called with the permission result: {@code PackageManager.PERMISSION_GRANTED}
     * or {@code PackageManager.PERMISSION_DENIED}.
     */
    @Override
    public abstract void onRequestPermission(int grantResult) throws RemoteException;
}
