package com.rosan.dhizuku.aidl;

import android.os.Bundle;

import com.rosan.dhizuku.aidl.IDhizukuBugreportListener;
import com.rosan.dhizuku.aidl.IDhizukuLockTaskModeListener;
import com.rosan.dhizuku.aidl.IDhizukuSecurityLogListener;
import com.rosan.dhizuku.aidl.IDhizukuRemoteProcess;
import com.rosan.dhizuku.aidl.IDhizukuUserServiceConnection;

interface IDhizuku {
    int getVersionCode() = 0;

    String getVersionName() = 1;

    boolean isPermissionGranted() = 2;

    // remote binder transact: 10

    IDhizukuRemoteProcess remoteProcess(in String[] cmd, in String[] env, in String dir) = 11;

    void bindUserService(in IDhizukuUserServiceConnection connection, in Bundle bundle) = 12;

    void unbindUserService(in Bundle bundle) = 13;

    void unbindUserServiceByConnection(in IDhizukuUserServiceConnection connection, in Bundle bundle) = 14;

    String[] getDelegatedScopes(String packageName) = 15;

    void setDelegatedScopes(String packageName,in String[] scopes) = 16;

    void addLockTaskModeListener(in IDhizukuLockTaskModeListener listener) = 17;

    void removeLockTaskModeListener(in IDhizukuLockTaskModeListener listener) = 18;

    boolean requestBugreport() = 19;

    void addBugreportListener(in IDhizukuBugreportListener listener) = 20;

    void removeBugreportListener(in IDhizukuBugreportListener listener) = 21;

    void setSecurityLoggingEnabled(boolean enabled) = 22;

    boolean isSecurityLoggingEnabled() = 23;

    void addSecurityLogListener(in IDhizukuSecurityLogListener listener) = 24;

    void removeSecurityLogListener(in IDhizukuSecurityLogListener listener) = 25;

    Bundle retrievePreRebootSecurityLogs() = 26;
}