package com.rosan.dhizuku.server_api;

import android.annotation.SuppressLint;
import android.annotation.TargetApi;
import android.app.admin.DevicePolicyManager;
import android.content.ComponentName;
import android.content.Context;
import android.os.Binder;
import android.os.Build;
import android.os.Bundle;
import android.os.IBinder;
import android.os.Parcel;
import android.os.RemoteException;
import android.util.Log;


import com.rosan.dhizuku.aidl.IDhizuku;
import com.rosan.dhizuku.aidl.IDhizukuBugreportListener;
import com.rosan.dhizuku.aidl.IDhizukuSecurityLogListener;
import com.rosan.dhizuku.aidl.IDhizukuClient;
import com.rosan.dhizuku.aidl.IDhizukuLockTaskModeListener;
import com.rosan.dhizuku.aidl.IDhizukuRemoteProcess;
import com.rosan.dhizuku.aidl.IDhizukuUserServiceConnection;
import com.rosan.dhizuku.api.DhizukuUserServiceArgs;
import com.rosan.dhizuku.shared.DhizukuVariables;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;

/**
 * Server side of the Dhizuku API.
 * Subclass it and implement {@link #checkCallingPermission}.
 */
public abstract class DhizukuService extends IDhizuku.Stub {
    private static final String TAG = "DhizukuService";

    protected Context mContext;

    protected DevicePolicyManager mManager;

    protected ComponentName mAdmin;

    protected IDhizukuClient mClient;

    /** Remote processes handed out to the current client, guarded by itself. */
    private final List<RemoteProcess> mProcesses = new ArrayList<>();

    /**
     * Create a service for {@code client}, acting as device admin {@code admin}.
     */
    public DhizukuService(Context context, ComponentName admin, IDhizukuClient client) {
        mContext = context;
        mManager = (DevicePolicyManager) context.getSystemService(Context.DEVICE_POLICY_SERVICE);
        mAdmin = admin;
        mClient = client;
        try {
            // registered once: destroy every remote process when the client dies
            if (client != null) client.asBinder().linkToDeath(this::destroyProcesses, 0);
        } catch (RemoteException ignored) {
            // client already dead, nothing was started yet
        }
    }

    private void destroyProcesses() {
        List<RemoteProcess> processes;
        synchronized (mProcesses) {
            processes = new ArrayList<>(mProcesses);
            mProcesses.clear();
        }
        for (RemoteProcess process : processes) {
            try {
                if (process.alive()) process.destroy();
            } catch (Throwable ignored) {
            }
        }
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public int getVersionCode() {
        return Variables.SERVICE_VERSION_CODE;
    }

    /**
     * Returns the version name of the Dhizuku Server API, the human-readable
     * counterpart of {@link #getVersionCode()} which returns the protocol
     * version used for feature detection.
     */
    @Override
    public String getVersionName() {
        return Variables.SERVICE_VERSION_NAME;
    }

    /**
     * Returns the protocol version reported by the connected client, or 0 when it is unknown.
     * The server app can use this to decide which callbacks the client understands.
     */
    protected int getClientVersionCode() {
        IDhizukuClient client = mClient;
        if (client == null) return 0;
        try {
            return client.getVersionCode();
        } catch (RemoteException e) {
            Log.e(TAG, "failed to read the client version", e);
            return 0;
        }
    }

    /**
     * {@inheritDoc}
     */
    public boolean isPermissionGranted() {
        try {
            enforceCallingPermission(null);
            return true;
        } catch (SecurityException ignored) {
            return false;
        }
    }

    /**
     * Whether the calling application may use {@code func}.
     */
    public abstract boolean checkCallingPermission(String func, int callingUid, int callingPid);

    /**
     * Throw {@link SecurityException} unless the caller may use {@code func}.
     */
    public final void enforceCallingPermission(String func) {
        int callingUid = Binder.getCallingUid();
        int callingPid = Binder.getCallingPid();

        if (callingUid == android.os.Process.myUid()) return;

        if (checkCallingPermission(func, callingUid, callingPid)) return;

        throw new SecurityException("Permission Denial: " + func
                + " is not allowed from pid="
                + callingPid + ", uid=" + callingUid);
    }

    /**
     * Handle a remote binder transaction. Override to customize.
     */
    public boolean onRemoteTransact(IBinder binder, int code, Parcel data, Parcel reply, int flags) {
        enforceCallingPermission("remote_transact");
        if (binder == null || data == null) return false;
        return DhizukuProcess.get().remoteTransact(binder, code, data, reply, flags);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean onTransact(int code, Parcel data, Parcel reply, int flags) throws RemoteException {
        if (code == DhizukuVariables.TRANSACT_CODE_REMOTE_BINDER) {
            Parcel remoteData = Parcel.obtain();
            try {
                data.enforceInterface(DhizukuVariables.BINDER_DESCRIPTOR);
                IBinder binder = data.readStrongBinder();
                int remoteCode = data.readInt();
                int remoteFlags = data.readInt();
                remoteData.appendFrom(data, data.dataPosition(), data.dataAvail());
                return onRemoteTransact(binder, remoteCode, remoteData, reply, remoteFlags);
            } finally {
                remoteData.recycle();
            }
        }
        return super.onTransact(code, data, reply, flags);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public IDhizukuRemoteProcess remoteProcess(String[] cmd, String[] env, String dir) throws RemoteException {
        enforceCallingPermission("remote_process");
        if (cmd == null || cmd.length == 0)
            throw new IllegalArgumentException("cmd is empty");
        LinkedHashMap<String, String> environment = new LinkedHashMap<>();
        if (env != null) for (String envstring : env) {
            if (envstring == null) continue;
            if (envstring.indexOf('\u0000') != -1)
                envstring = envstring.replaceFirst("\u0000.*", "");
            int sign =
                    envstring.indexOf('=');
            if (sign != -1)
                environment.put(envstring.substring(0, sign),
                        envstring.substring(sign + 1));
        }
        RemoteProcess process = new RemoteProcess(DhizukuProcess.get().remoteProcess(Arrays.asList(cmd), environment, dir));
        synchronized (mProcesses) {
            mProcesses.add(process);
        }
        return process;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void bindUserService(IDhizukuUserServiceConnection connection, Bundle bundle) throws RemoteException {
        enforceCallingPermission("bind_user_service");
        if (connection == null || bundle == null) return;
        int uid = Binder.getCallingUid();
        int pid = Binder.getCallingPid();
        DhizukuUserServiceArgs args = new DhizukuUserServiceArgs(bundle);
        enforceComponentBelongsToCaller(args.getComponentName());
        UserServiceConnections.bind(uid, pid, getClientVersionCode(), args, connection);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void unbindUserService(Bundle bundle) throws RemoteException {
        enforceCallingPermission("unbind_user_service");
        if (bundle == null) return;
        int uid = Binder.getCallingUid();
        int pid = Binder.getCallingPid();
        DhizukuUserServiceArgs args = new DhizukuUserServiceArgs(bundle);
        enforceComponentBelongsToCaller(args.getComponentName());
        UserServiceConnections.unbind(uid, pid, args);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void unbindUserServiceByConnection(IDhizukuUserServiceConnection connection, Bundle bundle) throws RemoteException {
        enforceCallingPermission("unbind_user_service");
        if (bundle == null) return;
        int uid = Binder.getCallingUid();
        int pid = Binder.getCallingPid();
        DhizukuUserServiceArgs args = new DhizukuUserServiceArgs(bundle);
        enforceComponentBelongsToCaller(args.getComponentName());
        UserServiceConnections.unbind(uid, pid, args, connection);
    }

    private void enforcePackageBelongsToCaller(String packageName) {
        int callingUid = Binder.getCallingUid();
        if (callingUid == android.os.Process.myUid()) return;
        String[] packages = mContext.getPackageManager().getPackagesForUid(callingUid);
        if (packageName == null || packages == null || !Arrays.asList(packages).contains(packageName))
            throw new SecurityException("Package " + packageName + " does not belong to uid " + callingUid);
    }

    private void enforceComponentBelongsToCaller(ComponentName component) {
        if (component == null)
            throw new SecurityException("UserService component is null");
        int callingUid = Binder.getCallingUid();
        if (callingUid == android.os.Process.myUid()) return;
        String[] packages = mContext.getPackageManager().getPackagesForUid(callingUid);
        if (packages == null || !Arrays.asList(packages).contains(component.getPackageName()))
            throw new SecurityException("Package " + component.getPackageName()
                    + " does not belong to uid " + callingUid);
    }

    private static void requireDelegatedScopesSupported() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O)
            throw new UnsupportedOperationException(
                    "delegated scopes require Android 8.0 or newer");
    }

    @SuppressLint("UseRequiresApi")
    @TargetApi(Build.VERSION_CODES.O)
    /**
     * {@inheritDoc}
     */
    @Override
    public String[] getDelegatedScopes(String packageName) throws RemoteException {
        enforceCallingPermission("get_delegated_scopes");
        requireDelegatedScopesSupported();
        enforcePackageBelongsToCaller(packageName);
        return mManager.getDelegatedScopes(mAdmin, packageName).toArray(new String[0]);
    }

    @SuppressLint("UseRequiresApi")
    @TargetApi(Build.VERSION_CODES.O)
    /**
     * {@inheritDoc}
     */
    @Override
    public void setDelegatedScopes(String packageName, String[] scopes) throws RemoteException {
        enforceCallingPermission("set_delegated_scopes");
        requireDelegatedScopesSupported();
        enforcePackageBelongsToCaller(packageName);
        mManager.setDelegatedScopes(mAdmin, packageName, Arrays.asList(scopes == null ? new String[0] : scopes));
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void addLockTaskModeListener(IDhizukuLockTaskModeListener listener) throws RemoteException {
        enforceCallingPermission("lock_task_mode_listener");
        LockTaskModeListeners.add(listener);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void removeLockTaskModeListener(IDhizukuLockTaskModeListener listener) throws RemoteException {
        enforceCallingPermission("lock_task_mode_listener");
        LockTaskModeListeners.remove(listener);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean requestBugreport() throws RemoteException {
        enforceCallingPermission("bugreport");
        int uid = Binder.getCallingUid();
        BugreportListeners.setPendingUid(uid);
        boolean accepted;
        try {
            accepted = mManager.requestBugreport(mAdmin);
        } catch (RuntimeException e) {
            BugreportListeners.clearPendingUid(uid);
            throw e;
        }
        if (!accepted) BugreportListeners.clearPendingUid(uid);
        return accepted;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void addBugreportListener(IDhizukuBugreportListener listener) throws RemoteException {
        enforceCallingPermission("bugreport");
        BugreportListeners.add(Binder.getCallingUid(), listener);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void removeBugreportListener(IDhizukuBugreportListener listener) throws RemoteException {
        enforceCallingPermission("bugreport");
        BugreportListeners.remove(listener);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void setSecurityLoggingEnabled(boolean enabled) throws RemoteException {
        enforceCallingPermission("security_logging");
        SecurityLogging.setEnabled(mContext, mAdmin, Binder.getCallingUid(), enabled);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean isSecurityLoggingEnabled() throws RemoteException {
        enforceCallingPermission("security_logging");
        return mManager.isSecurityLoggingEnabled(mAdmin);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void addSecurityLogListener(IDhizukuSecurityLogListener listener) throws RemoteException {
        enforceCallingPermission("security_logging");
        SecurityLogging.addListener(mContext, mAdmin, Binder.getCallingUid(), listener);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void removeSecurityLogListener(IDhizukuSecurityLogListener listener) throws RemoteException {
        enforceCallingPermission("security_logging");
        SecurityLogging.removeListener(listener);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Bundle retrievePreRebootSecurityLogs() throws RemoteException {
        enforceCallingPermission("security_logging");
        return SecurityLogging.pack(mManager.retrievePreRebootSecurityLogs(mAdmin));
    }
}
