package com.rosan.dhizuku.api;

import android.os.ParcelFileDescriptor;
import android.os.RemoteException;
import android.util.Log;

import com.rosan.dhizuku.aidl.IDhizukuRemoteProcess;

import java.io.InputStream;
import java.io.OutputStream;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/**
 * A process started by the Dhizuku server, usable like a local {@link Process}.
 */
public class DhizukuRemoteProcess extends Process {
    private static final String TAG = "DhizukuRemoteProcess";

    private volatile IDhizukuRemoteProcess remote;

    private OutputStream outputStream;

    private InputStream inputStream;

    private InputStream errorStream;

    private volatile CompletableFuture<Integer> exitFuture;

    DhizukuRemoteProcess(IDhizukuRemoteProcess remote) {
        this.remote = Objects.requireNonNull(remote);
        try {
            remote.asBinder().linkToDeath(() ->
                    DhizukuRemoteProcess.this.remote = null, 0);
        } catch (RemoteException e) {
            Log.e(TAG, "failed to link the client death recipient", e);
        }
    }

    /**
     * @return the remote binder, or null when the remote process has died.
     */
    private IDhizukuRemoteProcess remoteOrNull() {
        IDhizukuRemoteProcess remote = this.remote;
        if (remote == null || !remote.asBinder().isBinderAlive()) return null;
        return remote;
    }

    private IDhizukuRemoteProcess requireRemote() {
        IDhizukuRemoteProcess remote = remoteOrNull();
        if (remote == null) throw new IllegalStateException("remote process has died");
        return remote;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public synchronized OutputStream getOutputStream() {
        if (outputStream != null) return outputStream;
        try {
            outputStream = new ParcelFileDescriptor.AutoCloseOutputStream(requireRemote().getOutputStream());
        } catch (RemoteException e) {
            throw new RuntimeException(e);
        }
        return outputStream;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public synchronized InputStream getInputStream() {
        if (inputStream != null) return inputStream;
        try {
            inputStream = new ParcelFileDescriptor.AutoCloseInputStream(requireRemote().getInputStream());
        } catch (RemoteException e) {
            throw new RuntimeException(e);
        }
        return inputStream;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public synchronized InputStream getErrorStream() {
        if (errorStream != null) return errorStream;
        try {
            errorStream = new ParcelFileDescriptor.AutoCloseInputStream(requireRemote().getErrorStream());
        } catch (RemoteException e) {
            throw new RuntimeException(e);
        }
        return errorStream;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public int exitValue() {
        try {
            return requireRemote().exitValue();
        } catch (RemoteException e) {
            throw new RuntimeException(e);
        }
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void destroy() {
        IDhizukuRemoteProcess remote = remoteOrNull();
        if (remote == null) return;
        try {
            remote.destroy();
        } catch (RemoteException e) {
            throw new RuntimeException(e);
        }
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean isAlive() {
        IDhizukuRemoteProcess remote = remoteOrNull();
        if (remote == null) return false;
        try {
            return remote.alive();
        } catch (RemoteException ignored) {
            return false;
        }
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public int waitFor() {
        IDhizukuRemoteProcess remote = remoteOrNull();
        // the remote process died without reporting an exit code, treat as terminated
        if (remote == null) return 0;
        try {
            return remote.waitFor();
        } catch (RemoteException ignored) {
            return 0;
        }
    }

    /**
     * Wait for the process to exit without blocking the calling thread.
     * <p>
     * The future completes with the exit code, on a dedicated daemon thread that
     * blocks in {@link #waitFor()}. Repeated calls return the same future, so at
     * most one thread is started. As with {@link #waitFor()}, a remote process that
     * dies without reporting an exit code completes with {@code 0}.
     * Cancelling the future does not stop the process or the waiting thread.
     */
    public CompletableFuture<Integer> onExitAsync() {
        CompletableFuture<Integer> future = exitFuture;
        if (future != null) return future;
        synchronized (this) {
            if (exitFuture != null) return exitFuture;
            future = new CompletableFuture<>();
            exitFuture = future;
        }
        CompletableFuture<Integer> result = future;
        Thread thread = new Thread(() -> result.complete(waitFor()), "DhizukuRemoteProcess-onExit");
        thread.setDaemon(true);
        thread.start();
        return result;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean waitFor(long timeout, TimeUnit unit) {
        IDhizukuRemoteProcess remote = remoteOrNull();
        if (remote == null) return true;
        try {
            return remote.waitForTimeout(timeout, unit.toString());
        } catch (RemoteException ignored) {
            return true;
        }
    }
}
