package com.rosan.dhizuku.api;

import android.annotation.SuppressLint;
import android.annotation.TargetApi;

import android.app.ActivityThread;
import android.app.admin.DevicePolicyManager;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.app.admin.SecurityLog;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Parcel;
import android.os.RemoteException;
import android.util.Log;

import com.rosan.dhizuku.aidl.IDhizuku;
import com.rosan.dhizuku.shared.DhizukuVariables;

import java.io.File;
import java.util.Collections;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Entry point of the Dhizuku client API.
 * <p>
 * Call {@link #init(android.content.Context)} first, then request the permission
 * and use the privileged APIs.
 */
public class Dhizuku {

    private static final String TAG = "Dhizuku";

    @SuppressLint("StaticFieldLeak")
    private static volatile Context mContext = null;

    private static volatile ComponentName mOwnerComponent;

    private static final DhizukuClient CLIENT = new DhizukuClient();

    private static volatile IDhizuku remote = null;

    // serializes init() so concurrent callers don't all hit the provider
    private static final Object INIT_LOCK = new Object();

    private static volatile int mServerVersion = -1;

    /**
     * Get the device/profile owner component of the Dhizuku server.
     */
    public static ComponentName getDhizukuComponent(Context context) {
        return getOwnerComponent(context);
    }

    /**
     * Get the device/profile owner component of the Dhizuku server.
     */
    public static ComponentName getOwnerComponent(Context context) {
        DevicePolicyManager manager = (DevicePolicyManager) context.getSystemService(Context.DEVICE_POLICY_SERVICE);
        return getOwnerComponent(manager);
    }

    /**
     * Get the device/profile owner component of the Dhizuku server.
     */
    public static ComponentName getOwnerComponent(DevicePolicyManager manager) {
        ComponentName component = null;
        List<ComponentName> admins = manager.getActiveAdmins();
        if (admins == null)
            return component;
        for (ComponentName admin : admins) {
            String packageName = admin.getPackageName();
            if (manager.isDeviceOwnerApp(packageName)) {
                component = admin;
                break;
            }
            if (manager.isProfileOwnerApp(packageName)) component = admin;
        }
        return component;
    }

    /**
     * @see #init(Context)
     */
    public static boolean init() {
        if (mContext == null) mContext = ActivityThread.currentActivityThread().getApplication();
        return init(mContext);
    }

    /**
     * Request binder from Dhizuku.
     *
     * @param context Context of this application that support ContentProvider request.
     * @return If binder is received. (If not, maybe (Dhizuku not working / Dhizuku not active / Dhizuku not installed))
     */
    public static boolean init(Context context) {
        if (context == null) return false;
        synchronized (INIT_LOCK) {
            return initLocked(context);
        }
    }

    private static boolean initLocked(Context context) {
        DevicePolicyManager manager = (DevicePolicyManager) context.getSystemService(Context.DEVICE_POLICY_SERVICE);
        IDhizuku server = remote;
        if (server != null && server.asBinder().isBinderAlive()) {
            ComponentName owner = mOwnerComponent;
            if (owner != null) {
                String currentOwnerPackageName = owner.getPackageName();
                if (manager.isDeviceOwnerApp(currentOwnerPackageName) || manager.isProfileOwnerApp(currentOwnerPackageName))
                    return true;
            }
        }

        ComponentName ownerComponent = getOwnerComponent(context);
        if (ownerComponent == null) return false;
        mOwnerComponent = ownerComponent;
        String packageName = ownerComponent.getPackageName();
        String authority = DhizukuVariables.getProviderAuthorityName(packageName);

        Uri uri = new Uri.Builder().scheme(ContentResolver.SCHEME_CONTENT).authority(authority).build();
        Bundle extras = new Bundle();
        extras.putBinder(DhizukuVariables.EXTRA_CLIENT, CLIENT.asBinder());
        Bundle bundle;
        try {
            bundle = context.getContentResolver().call(uri, DhizukuVariables.PROVIDER_METHOD_CLIENT, null, extras);
        } catch (Exception e) {
            Log.e(TAG, "failed to request the server binder", e);
            return false;
        }
        if (bundle == null) return false;
        IBinder iBinder = bundle.getBinder(DhizukuVariables.PARAM_DHIZUKU_BINDER);
        if (iBinder == null) return false;
        DhizukuServiceConnections.reset();
        remote = IDhizuku.Stub.asInterface(iBinder);
        mServerVersion = -1;
        try {
            iBinder.linkToDeath(() -> {
                synchronized (INIT_LOCK) {
                    IDhizuku current = remote;
                    if (current == null || current.asBinder() != iBinder) return;
                    remote = null;
                    mServerVersion = -1;
                    DhizukuServiceConnections.reset();
                }
            }, 0);
        } catch (RemoteException e) {
            Log.e(TAG, "failed to link the server death recipient", e);
        }
        mContext = context;
        return true;
    }

    private static Context requireContext() {
        Context context = mContext;
        if (context == null) throw new IllegalStateException("Dhizuku.init(context) must be called first");
        return context;
    }

    private static IDhizuku requireServer() {
        IDhizuku server = remote;
        // pingBinder() is a sync PING_TRANSACTION; pinging a frozen process gets it killed
        if (server != null && server.asBinder().isBinderAlive()) return server;
        Context context = mContext;
        if (context != null && init(context)) {
            server = remote;
            if (server != null) return server;
        }
        throw new IllegalStateException("binder haven't been received");
    }

    /**
     * The first server api version that ships
     * {@link #addLockTaskModeListener(DhizukuLockTaskModeListener)}.
     * Server api 0.2.0 already implements it, so code 8 is the real floor.
     */
    private static final int MIN_SERVER_VERSION_LOCK_TASK_LISTENER = 8;

    /**
     * The first server api version that reports start failures through
     * {@link DhizukuUserServiceErrorListener}. Older servers rely on the client timeout only.
     */
    private static final int MIN_SERVER_VERSION_USER_SERVICE_ERROR = 10;

    /**
     * Throw when the connected server predates the requested feature.
     */
    private static void requireServerVersion(int minVersion, String feature) {
        int version = mServerVersion;
        if (version < 0) version = getVersionCode();
        if (version < minVersion)
            throw new UnsupportedOperationException(feature + " requires Dhizuku Server API version "
                    + minVersion + " or newer, but the server is version " + version);
    }

    /**
     * get the version code of Dhizuku Server, some function will changed in different Dhizuku Server.
     *
     * @return server version code
     */
    public static int getVersionCode() {
        try {
            int version = requireServer().getVersionCode();
            mServerVersion = version;
            return version;
        } catch (RemoteException e) {
            throw new RuntimeException(e);
        }
    }

    /**
     * get the version name of Dhizuku Server API, a human-readable counterpart
     * of {@link #getVersionCode()}.
     *
     * @return server api version name
     */
    public static String getVersionName() {
        try {
            return requireServer().getVersionName();
        } catch (RemoteException e) {
            throw new RuntimeException(e);
        }
    }

    /**
     * Get the package name of the Dhizuku server (device/profile owner).
     */
    public static String getOwnerPackageName() {
        return getOwnerComponent().getPackageName();
    }

    /**
     * Get the device/profile owner component of the Dhizuku server.
     */
    public static ComponentName getOwnerComponent() {
        ComponentName component = mOwnerComponent;
        if (component == null) throw new IllegalStateException("owner component haven't been received");
        return component;
    }

    /**
     * @return true when a live binder to the Dhizuku server has already been obtained,
     * false when {@link #init(Context)} has not succeeded or the server has restarted.
     */
    public static boolean isInitialized() {
        IDhizuku server = remote;
        return server != null && server.asBinder().isBinderAlive();
    }

    /**
     * @return true when Dhizuku is installed, activated as device owner and reachable.
     * This never throws, so it is safe to use for deciding what UI to show.
     */
    public static boolean isAvailable() {
        Context context = mContext;
        if (context == null) return false;
        try {
            return init(context);
        } catch (RuntimeException e) {
            Log.e(TAG, "failed to check availability", e);
            return false;
        }
    }

    /**
     * @return the server version code, or {@code fallback} when the server is unreachable.
     */
    public static int getVersionCodeOr(int fallback) {
        try {
            return getVersionCode();
        } catch (RuntimeException e) {
            return fallback;
        }
    }

    /**
     * @return the server version name, or {@code fallback} when the server is unreachable.
     */
    public static String getVersionNameOr(String fallback) {
        try {
            return getVersionName();
        } catch (RuntimeException e) {
            return fallback;
        }
    }

    /**
     * check the permission that can use privileged method.
     *
     * @return boolean
     */
    public static boolean isPermissionGranted() {
        try {
            return requireServer().isPermissionGranted();
        } catch (RemoteException e) {
            throw new RuntimeException(e);
        }
    }

    private static final long REQUEST_PERMISSION_TIMEOUT_MS = 15_000;

    /**
     * Request the permission that can use privileged method.
     * <p>
     * If the server does not answer within 15 seconds, the listener is called with
     * {@link PackageManager#PERMISSION_DENIED}.
     */
    public static void requestPermission(DhizukuRequestPermissionListener listener) {
        requestPermission(requireContext(), listener);
    }

    /**
     * Request the permission that can use privileged method.
     * <p>
     * The future completes with {@link PackageManager#PERMISSION_GRANTED} or
     * {@link PackageManager#PERMISSION_DENIED}. As with
     * {@link #requestPermission(DhizukuRequestPermissionListener)}, a server that does not
     * answer within 15 seconds counts as denied, so denial is a normal result rather than
     * an exceptional completion. The future only completes exceptionally when the request
     * itself cannot be made, for example because {@link #init(Context)} was not called.
     * <p>
     * Cancelling the future does not dismiss the permission dialog the server shows.
     * Dependent stages run on the thread that completes the future, which is the main
     * thread for the timeout and a binder thread otherwise; use
     * {@code thenApplyAsync(..., executor)} for heavy work.
     */
    public static CompletableFuture<Integer> requestPermissionAsync() {
        CompletableFuture<Integer> future = new CompletableFuture<>();
        try {
            requestPermission(new DhizukuRequestPermissionListener() {
                /**
                 * {@inheritDoc}
                 */
                @Override
                public void onRequestPermission(int grantResult) {
                    future.complete(grantResult);
                }
            });
        } catch (RuntimeException e) {
            future.completeExceptionally(e);
        }
        return future;
    }

    private static void requestPermission(Context context, DhizukuRequestPermissionListener listener) {
        if (listener == null) throw new NullPointerException("listener == null");

        Handler handler = new Handler(Looper.getMainLooper());
        AtomicBoolean finished = new AtomicBoolean(false);
        Runnable timeout = () -> {
            if (!finished.compareAndSet(false, true)) return;
            try {
                listener.onRequestPermission(PackageManager.PERMISSION_DENIED);
            } catch (RemoteException ignored) {
            }
        };

        DhizukuRequestPermissionListener wrapper = new DhizukuRequestPermissionListener() {
            /**
             * {@inheritDoc}
             */
            @Override
            public void onRequestPermission(int grantResult) throws RemoteException {
                if (!finished.compareAndSet(false, true)) return;
                handler.removeCallbacks(timeout);
                listener.onRequestPermission(grantResult);
            }
        };

        Bundle bundle = new Bundle();
        bundle.putInt(DhizukuVariables.PARAM_CLIENT_UID, context.getApplicationInfo().uid);
        bundle.putBinder(DhizukuVariables.PARAM_CLIENT_REQUEST_PERMISSION_BINDER, wrapper.asBinder());

        String packageName = getOwnerPackageName();
        String action = DhizukuVariables.getActionRequestPermission(packageName);

        Intent intent = new Intent(action)
                .setPackage(packageName)
                .putExtras(bundle)
                .putExtra("bundle", bundle) // Will be deprecated in the future.
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK | Intent.FLAG_ACTIVITY_NEW_TASK);

        handler.postDelayed(timeout, REQUEST_PERMISSION_TIMEOUT_MS);
        try {
            context.startActivity(intent);
        } catch (ActivityNotFoundException ignored) {
            if (!finished.compareAndSet(false, true)) return;
            handler.removeCallbacks(timeout);
            try {
                listener.onRequestPermission(PackageManager.PERMISSION_DENIED);
            } catch (RemoteException unused) {
            }
        }
    }

    /**
     * you can transact the IBinder by Dhizuku Server.
     * and your can also use {@link #binderWrapper(IBinder)}.
     */
    public static boolean remoteTransact(IBinder iBinder, int code, Parcel data, Parcel reply, int flags) {
        boolean result;
        Parcel remoteData = Parcel.obtain();
        try {
            remoteData.writeInterfaceToken(DhizukuVariables.BINDER_DESCRIPTOR);
            remoteData.writeStrongBinder(iBinder);
            remoteData.writeInt(code);
            remoteData.writeInt(flags);
            remoteData.appendFrom(data, 0, data.dataSize());
            result = requireServer().asBinder().transact(DhizukuVariables.TRANSACT_CODE_REMOTE_BINDER, remoteData, reply, 0);
        } catch (RemoteException e) {
            throw new RuntimeException(e);
        } finally {
            remoteData.recycle();
        }
        return result;
    }

    /**
     * Wrap the binder so that all transacts are requested by a remote server.
     */
    public static IBinder binderWrapper(IBinder iBinder) {
        return new DhizukuBinderWrapper(iBinder);
    }

    /**
     * create a process that work in remote server.
     */
    public static DhizukuRemoteProcess newProcess(String[] cmd, String[] env, File dir) {
        try {
            return new DhizukuRemoteProcess(requireServer().remoteProcess(cmd, env, dir != null ? dir.getPath() : null));
        } catch (RemoteException e) {
            throw new RuntimeException(e);
        }
    }

    /**
     * start a UserService.
     *
     * @throws RuntimeException if the server is unreachable.
     */
    public static void startUserService(DhizukuUserServiceArgs args) {
        try {
            DhizukuServiceConnections.start(requireServer(), args);
        } catch (RemoteException e) {
            throw new RuntimeException(e);
        }
    }

    /**
     * stop a UserService.
     *
     * @throws RuntimeException if the server is unreachable.
     */
    public static void stopUserService(DhizukuUserServiceArgs args) {
        try {
            DhizukuServiceConnections.stop(requireServer(), args);
        } catch (RemoteException e) {
            throw new RuntimeException(e);
        }
    }

    /**
     * bind a UserService.
     *
     * @throws RuntimeException if the server is unreachable.
     */
    public static boolean bindUserService(DhizukuUserServiceArgs args, ServiceConnection connection) {
        return bindUserService(args, connection, DhizukuServiceConnections.DEFAULT_BIND_TIMEOUT_MS, null);
    }

    /**
     * bind a UserService.
     * <p>
     * Unlike {@link #bindUserService(DhizukuUserServiceArgs, ServiceConnection)}, this overload
     * reports the cases where the service never comes up. Without it a failure to start the
     * service process is invisible: the binder call succeeds, but {@code connection} is never
     * invoked and nothing tells the caller why.
     *
     * @param args the service to bind.
     * @param connection notified when the service connects.
     * @param timeoutMs how long to wait for the first connection before reporting
     * {@link DhizukuUserServiceError#TIMEOUT}. Use a value {@code <= 0} to disable the timeout.
     * @param errorListener notified when the service fails to start or dies, may be null.
     * @return true when the request was handed to the server.
     * @throws RuntimeException if the server is unreachable.
     */
    public static boolean bindUserService(DhizukuUserServiceArgs args, ServiceConnection connection, long timeoutMs, DhizukuUserServiceErrorListener errorListener) {
        try {
            IDhizuku server = requireServer();
            DhizukuUserServiceErrorListener listener = errorListener;
            if (listener != null && getVersionCodeOr(0) < MIN_SERVER_VERSION_USER_SERVICE_ERROR) {
                Log.w(TAG, "server does not report user service failures, relying on the timeout only");
                listener = null;
            }
            DhizukuServiceConnections.bind(server, args, connection, listener, timeoutMs);
            return true;
        } catch (RemoteException e) {
            throw new RuntimeException(e);
        }
    }

    private static final Map<ServiceConnection, List<ServiceConnection>> ASYNC_WRAPPERS =
            Collections.synchronizedMap(new WeakHashMap<>());

    /**
     * bind a UserService.
     * <p>
     * The future completes with the service binder once connected. When the service
     * never comes up, it completes exceptionally with a
     * {@link DhizukuUserServiceException} whose reason is one of the constants in
     * {@link DhizukuUserServiceError}.
     * <p>
     * This overload keeps the binding for the lifetime of the process. Use
     * {@link #bindUserServiceAsync(DhizukuUserServiceArgs, ServiceConnection, long)}
     * when the service should be unbindable or its death should be observed.
     */
    public static CompletableFuture<IBinder> bindUserServiceAsync(DhizukuUserServiceArgs args) {
        return bindUserServiceAsync(args, new ServiceConnection() {
            /**
             * {@inheritDoc}
             */
            @Override
            public void onServiceConnected(ComponentName name, IBinder service) {
            }

            /**
             * {@inheritDoc}
             */
            @Override
            public void onServiceDisconnected(ComponentName name) {
            }
        }, DhizukuServiceConnections.DEFAULT_BIND_TIMEOUT_MS);
    }

    /**
     * bind a UserService.
     * <p>
     * The future completes with the service binder once connected, on the main thread.
     * When the service never comes up, it completes exceptionally with a
     * {@link DhizukuUserServiceException} whose reason is one of the constants in
     * {@link DhizukuUserServiceError}. A server older than api version 10 does not
     * report start failures, so only the timeout applies there.
     * <p>
     * The future is a one-shot result: it does not report the service dying after it
     * connected. {@code connection} still receives the usual connect and disconnect
     * callbacks, and {@link #unbindUserService(ServiceConnection)} detaches it as usual.
     * Cancelling the future does not unbind the service.
     *
     * @param args the service to bind.
     * @param connection notified when the service connects and disconnects.
     * @param timeoutMs how long to wait for the first connection before completing
     * exceptionally with {@link DhizukuUserServiceError#TIMEOUT}.
     * Use a value {@code <= 0} to disable the timeout.
     */
    public static CompletableFuture<IBinder> bindUserServiceAsync(DhizukuUserServiceArgs args, ServiceConnection connection, long timeoutMs) {
        if (connection == null) throw new NullPointerException("connection == null");
        CompletableFuture<IBinder> future = new CompletableFuture<>();
        ServiceConnection wrapper = new ServiceConnection() {
            /**
             * {@inheritDoc}
             */
            @Override
            public void onServiceConnected(ComponentName name, IBinder service) {
                future.complete(service);
                connection.onServiceConnected(name, service);
            }

            /**
             * {@inheritDoc}
             */
            @Override
            public void onServiceDisconnected(ComponentName name) {
                connection.onServiceDisconnected(name);
            }
        };
        synchronized (ASYNC_WRAPPERS) {
            List<ServiceConnection> wrappers = ASYNC_WRAPPERS.get(connection);
            if (wrappers == null) {
                wrappers = new ArrayList<>();
                ASYNC_WRAPPERS.put(connection, wrappers);
            }
            wrappers.add(wrapper);
        }
        try {
            bindUserService(args, wrapper, timeoutMs,
                    (name, reason, cause) -> future.completeExceptionally(
                            new DhizukuUserServiceException(name, reason, cause)));
        } catch (RuntimeException e) {
            future.completeExceptionally(e);
        }
        return future;
    }

    /**
     * unbind a UserService.
     *
     * @throws RuntimeException if the server is unreachable.
     */
    public static boolean unbindUserService(ServiceConnection connection) {
        return unbindUserService(connection, true);
    }

    /**
     * unbind a UserService.
     * <p>
     * When several connections share one component, passing {@code false} only detaches this
     * connection and leaves the service running for the others.
     *
     * @param connection the connection to remove.
     * @param releaseServer whether the server should also be told to release the service.
     * @throws RuntimeException if the server is unreachable.
     */
    public static boolean unbindUserService(ServiceConnection connection, boolean releaseServer) {
        try {
            IDhizuku server = requireServer();
            List<ServiceConnection> wrappers;
            synchronized (ASYNC_WRAPPERS) {
                wrappers = ASYNC_WRAPPERS.remove(connection);
            }
            if (wrappers == null) {
                DhizukuServiceConnections.unbind(server, connection, releaseServer);
            } else {
                for (ServiceConnection wrapper : wrappers) {
                    DhizukuServiceConnections.unbind(server, wrapper, releaseServer);
                }
            }
            return true;
        } catch (RemoteException e) {
            throw new RuntimeException(e);
        }
    }

    private static void requireDelegatedScopesSupported() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O)
            throw new UnsupportedOperationException(
                    "delegated scopes require Android 8.0 or newer");
    }

    /**
     * Get the delegated scopes granted to this application.
     * <p>
     * Requires Android 8.0 (API 26) or later.
     */
    @SuppressLint("UseRequiresApi")
    @TargetApi(Build.VERSION_CODES.O)
    public static String[] getDelegatedScopes() {
        requireDelegatedScopesSupported();
        try {
            return requireServer().getDelegatedScopes(requireContext().getPackageName());
        } catch (RemoteException e) {
            throw new RuntimeException(e);
        }
    }

    /**
     * Set the delegated scopes granted to this application.
     * <p>
     * Requires Android 8.0 (API 26) or later.
     */
    @SuppressLint("UseRequiresApi")
    @TargetApi(Build.VERSION_CODES.O)
    public static void setDelegatedScopes(String[] scopes) {
        requireDelegatedScopesSupported();
        try {
            requireServer().setDelegatedScopes(requireContext().getPackageName(), scopes);
        } catch (RemoteException e) {
            throw new RuntimeException(e);
        }
    }

    /**
     * Register a listener that is called when the device enters or exits lock task mode.
     * <p>
     * Lock task mode callbacks ({@code DeviceAdminReceiver.onLockTaskModeEntering} /
     * {@code onLockTaskModeExiting}) are only delivered to the device owner (Dhizuku Server)
     * itself. This API forwards those events to your application.
     * <p>
     * Requires permission granted by {@link #requestPermission(DhizukuRequestPermissionListener)}
     * and a server that supports this API (see {@link #getVersionCode()}).
     *
     * @see #removeLockTaskModeListener(DhizukuLockTaskModeListener)
     */
    public static void addLockTaskModeListener(DhizukuLockTaskModeListener listener) {
        requireServerVersion(MIN_SERVER_VERSION_LOCK_TASK_LISTENER, "addLockTaskModeListener");
        try {
            requireServer().addLockTaskModeListener(listener);
        } catch (RemoteException e) {
            throw new RuntimeException(e);
        }
    }

    /**
     * Unregister a listener registered by {@link #addLockTaskModeListener(DhizukuLockTaskModeListener)}.
     */
    public static void removeLockTaskModeListener(DhizukuLockTaskModeListener listener) {
        requireServerVersion(MIN_SERVER_VERSION_LOCK_TASK_LISTENER, "removeLockTaskModeListener");
        try {
            requireServer().removeLockTaskModeListener(listener);
        } catch (RemoteException e) {
            throw new RuntimeException(e);
        }
    }

    /**
     * The first server api version that ships the bugreport and security log APIs.
     */
    private static final int MIN_SERVER_VERSION_BUGREPORT_SECURITY_LOG = 13;

    /**
     * Request a bugreport.
     * <p>
     * The result is delivered to the {@link DhizukuBugreportListener}s registered by
     * your application. Register one first, or use {@link #requestBugreportAsync()}.
     * Bugreports contain sensitive logs, so this requires the bugreport permission
     * to be enabled for your application in Dhizuku, on top of the usual permission.
     * <p>
     * On a device with secondary users or profiles that are not affiliated with the
     * device owner, the request throws {@link SecurityException}.
     *
     * @return true when the request was accepted, false when a bugreport is already
     * being collected.
     */
    public static boolean requestBugreport() {
        requireServerVersion(MIN_SERVER_VERSION_BUGREPORT_SECURITY_LOG, "requestBugreport");
        try {
            return requireServer().requestBugreport();
        } catch (RemoteException e) {
            throw new RuntimeException(e);
        }
    }

    /**
     * Register a listener that receives the result of {@link #requestBugreport()}.
     *
     * @see #removeBugreportListener(DhizukuBugreportListener)
     */
    public static void addBugreportListener(DhizukuBugreportListener listener) {
        requireServerVersion(MIN_SERVER_VERSION_BUGREPORT_SECURITY_LOG, "addBugreportListener");
        try {
            requireServer().addBugreportListener(listener);
        } catch (RemoteException e) {
            throw new RuntimeException(e);
        }
    }

    /**
     * Unregister a listener registered by {@link #addBugreportListener(DhizukuBugreportListener)}.
     */
    public static void removeBugreportListener(DhizukuBugreportListener listener) {
        requireServerVersion(MIN_SERVER_VERSION_BUGREPORT_SECURITY_LOG, "removeBugreportListener");
        try {
            requireServer().removeBugreportListener(listener);
        } catch (RemoteException e) {
            throw new RuntimeException(e);
        }
    }

    /**
     * Request a bugreport.
     * <p>
     * The future completes with the shared bugreport, or exceptionally with a
     * {@link DhizukuBugreportException} when collection fails or the user declines
     * to share it. It also completes exceptionally when a bugreport is already being
     * collected. Collecting a bugreport can take minutes, so there is no timeout.
     * Cancelling the future does not cancel the collection.
     *
     * @see #requestBugreport()
     */
    public static CompletableFuture<DhizukuBugreport> requestBugreportAsync() {
        CompletableFuture<DhizukuBugreport> future = new CompletableFuture<>();
        DhizukuBugreportListener listener = new DhizukuBugreportListener() {
            /**
             * {@inheritDoc}
             */
            @Override
            public void onBugreportShared(String hash, android.os.ParcelFileDescriptor fd) {
                removeBugreportListener(this);
                future.complete(new DhizukuBugreport(hash, fd));
            }

            /**
             * {@inheritDoc}
             */
            @Override
            public void onBugreportFailed(int reason) {
                removeBugreportListener(this);
                future.completeExceptionally(new DhizukuBugreportException(reason));
            }

            /**
             * {@inheritDoc}
             */
            @Override
            public void onBugreportSharingDeclined() {
                removeBugreportListener(this);
                future.completeExceptionally(new DhizukuBugreportException(true));
            }
        };
        try {
            addBugreportListener(listener);
            if (!requestBugreport()) {
                removeBugreportListener(listener);
                future.completeExceptionally(new IllegalStateException(
                        "a bugreport is already being collected"));
            }
        } catch (RuntimeException e) {
            try {
                removeBugreportListener(listener);
            } catch (RuntimeException ignored) {
            }
            future.completeExceptionally(e);
        }
        return future;
    }

    /**
     * Enable or disable security logging.
     * <p>
     * Logging is shared by the whole device: it stays enabled while at least one
     * application has requested it, and is disabled when the last one turns it off
     * or dies. Events are pushed to {@link DhizukuSecurityLogListener}s; register
     * one to receive them. Security logs contain sensitive information, so this
     * requires the security logging permission to be enabled for your application
     * in Dhizuku, on top of the usual permission.
     */
    public static void setSecurityLoggingEnabled(boolean enabled) {
        requireServerVersion(MIN_SERVER_VERSION_BUGREPORT_SECURITY_LOG, "setSecurityLoggingEnabled");
        try {
            requireServer().setSecurityLoggingEnabled(enabled);
        } catch (RemoteException e) {
            throw new RuntimeException(e);
        }
    }

    /**
     * @return whether security logging is currently enabled on the device,
     * by any application.
     */
    public static boolean isSecurityLoggingEnabled() {
        requireServerVersion(MIN_SERVER_VERSION_BUGREPORT_SECURITY_LOG, "isSecurityLoggingEnabled");
        try {
            return requireServer().isSecurityLoggingEnabled();
        } catch (RemoteException e) {
            throw new RuntimeException(e);
        }
    }

    /**
     * Register a listener that receives security log events.
     *
     * @see #removeSecurityLogListener(DhizukuSecurityLogListener)
     * @see #setSecurityLoggingEnabled(boolean)
     */
    public static void addSecurityLogListener(DhizukuSecurityLogListener listener) {
        requireServerVersion(MIN_SERVER_VERSION_BUGREPORT_SECURITY_LOG, "addSecurityLogListener");
        try {
            requireServer().addSecurityLogListener(listener);
        } catch (RemoteException e) {
            throw new RuntimeException(e);
        }
    }

    /**
     * Unregister a listener registered by {@link #addSecurityLogListener(DhizukuSecurityLogListener)}.
     */
    public static void removeSecurityLogListener(DhizukuSecurityLogListener listener) {
        requireServerVersion(MIN_SERVER_VERSION_BUGREPORT_SECURITY_LOG, "removeSecurityLogListener");
        try {
            requireServer().removeSecurityLogListener(listener);
        } catch (RemoteException e) {
            throw new RuntimeException(e);
        }
    }

    /**
     * Retrieve the security logs from before the last reboot.
     * <p>
     * Unlike the pushed batches, this does not consume anything and can be called
     * repeatedly. Requires the same permission as
     * {@link #setSecurityLoggingEnabled(boolean)}.
     *
     * @return the pre-reboot events, or an empty list when there are none.
     */
    public static List<SecurityLog.SecurityEvent> retrievePreRebootSecurityLogs() {
        requireServerVersion(MIN_SERVER_VERSION_BUGREPORT_SECURITY_LOG, "retrievePreRebootSecurityLogs");
        try {
            Bundle bundle = requireServer().retrievePreRebootSecurityLogs();
            List<SecurityLog.SecurityEvent> events = DhizukuSecurityLogListener.unpack(bundle);
            return events != null ? events : Collections.emptyList();
        } catch (RemoteException e) {
            throw new RuntimeException(e);
        }
    }
}
