package com.rosan.dhizuku.api;

import android.os.IBinder;
import android.os.IInterface;
import android.os.Parcel;
import android.os.RemoteException;

import java.io.FileDescriptor;
import java.util.Objects;

/**
 * An {@link IBinder} that forwards transactions through the Dhizuku server,
 * so the caller can use system services with device owner privileges.
 */
public class DhizukuBinderWrapper implements IBinder {
    private final IBinder target;

    DhizukuBinderWrapper(IBinder target) {
        this.target = Objects.requireNonNull(target);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public String getInterfaceDescriptor() throws RemoteException {
        return target.getInterfaceDescriptor();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean pingBinder() {
        return target.pingBinder();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean isBinderAlive() {
        return target.isBinderAlive();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public IInterface queryLocalInterface(String descriptor) {
        return null;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void dump(FileDescriptor fd, String[] args) throws RemoteException {
        target.dump(fd, args);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void dumpAsync(FileDescriptor fd, String[] args) throws RemoteException {
        target.dumpAsync(fd, args);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean transact(int code, Parcel data, Parcel reply, int flags) throws RemoteException {
        return Dhizuku.remoteTransact(target, code, data, reply, flags);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void linkToDeath(DeathRecipient recipient, int flags) throws RemoteException {
        target.linkToDeath(recipient, flags);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean unlinkToDeath(DeathRecipient recipient, int flags) {
        return target.unlinkToDeath(recipient, flags);
    }
}
