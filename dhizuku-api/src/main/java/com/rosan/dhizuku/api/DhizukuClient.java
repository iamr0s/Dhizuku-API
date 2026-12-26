package com.rosan.dhizuku.api;

import android.os.RemoteException;

import com.rosan.dhizuku.aidl.IDhizukuClient;
import com.rosan.dhizuku.shared.DhizukuVariables;

/**
 * Client callback binder handed to the Dhizuku server.
 */
public class DhizukuClient extends IDhizukuClient.Stub {
    @Override
    /**
     * {@inheritDoc}
     */
    public int getVersionCode() throws RemoteException {
        return DhizukuVariables.CLIENT_VERSION_CODE;
    }
}
