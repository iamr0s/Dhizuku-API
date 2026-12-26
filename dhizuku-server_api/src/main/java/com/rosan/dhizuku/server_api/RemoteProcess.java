package com.rosan.dhizuku.server_api;

import android.os.ParcelFileDescriptor;
import android.os.RemoteException;
import android.util.Log;

import com.rosan.dhizuku.aidl.IDhizukuRemoteProcess;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * Server side of a remote process.
 */
public class RemoteProcess extends IDhizukuRemoteProcess.Stub {
    private static final String TAG = "DhizukuRemoteProcess";

    protected Process mProcess;

    private ParcelFileDescriptor mOut;

    private ParcelFileDescriptor mIn;

    private ParcelFileDescriptor mErr;

    /**
     * Wrap {@code process} for remote access.
     */
    public RemoteProcess(Process process) {
        mProcess = process;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public synchronized ParcelFileDescriptor getOutputStream() throws RemoteException {
        if (mOut != null) return mOut;
        mOut = parcelable(mProcess.getOutputStream());
        return mOut;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public synchronized ParcelFileDescriptor getInputStream() throws RemoteException {
        if (mIn != null) return mIn;
        mIn = parcelable(mProcess.getInputStream());
        return mIn;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public synchronized ParcelFileDescriptor getErrorStream() throws RemoteException {
        if (mErr != null) return mErr;
        mErr = parcelable(mProcess.getErrorStream());
        return mErr;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public int exitValue() throws RemoteException {
        return mProcess.exitValue();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void destroy() throws RemoteException {
        mProcess.destroy();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean alive() throws RemoteException {
        try {
            exitValue();
            return false;
        } catch (IllegalThreadStateException ignored) {
            return true;
        }
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public int waitFor() throws RemoteException {
        try {
            return mProcess.waitFor();
        } catch (InterruptedException e) {
            throw new RuntimeException(e);
        }
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean waitForTimeout(long timeout, String unitName) throws RemoteException {
        TimeUnit unit = TimeUnit.valueOf(unitName);
        long startTime = System.nanoTime();
        long rem = unit.toNanos(timeout);

        do {
            try {
                exitValue();
                return true;
            } catch (IllegalThreadStateException ignored) {
                if (rem > 0) {
                    try {
                        Thread.sleep(Math.min(TimeUnit.NANOSECONDS.toMillis(rem) + 1, 100));
                    } catch (InterruptedException e) {
                        throw new RuntimeException(e);
                    }
                }
            }
            rem = unit.toNanos(timeout) - (System.nanoTime() - startTime);
        } while (rem > 0);
        return false;
    }

    /**
     * Wrap an input stream as a parcelable file descriptor.
     */
    public static ParcelFileDescriptor parcelable(InputStream stream) {
        try {
            ParcelFileDescriptor[] pipe = ParcelFileDescriptor.createPipe();
            transfer(stream, new ParcelFileDescriptor.AutoCloseOutputStream(pipe[1]));
            return pipe[0];
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    /**
     * Wrap an output stream as a parcelable file descriptor.
     */
    public static ParcelFileDescriptor parcelable(OutputStream stream) {
        try {
            ParcelFileDescriptor[] pipe = ParcelFileDescriptor.createPipe();
            transfer(new ParcelFileDescriptor.AutoCloseInputStream(pipe[0]), stream);
            return pipe[1];
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    private static final ExecutorService TRANSFER_EXECUTOR = Executors.newCachedThreadPool(runnable -> {
        Thread thread = new Thread(runnable, "DhizukuRemoteProcess-transfer");
        thread.setDaemon(true);
        return thread;
    });

    /**
     * Copy all bytes from {@code in} to {@code out}.
     */
    public static void transfer(InputStream in, OutputStream out) {
        TRANSFER_EXECUTOR.execute(() -> {
            byte[] buf = new byte[8 * 1024];
            int len;
            try {
                while (true) {
                    len = in.read(buf);
                    if (len <= 0) break;
                    out.write(buf, 0, len);
                    out.flush();
                }
            } catch (IOException e) {
                // runs on a daemon thread, so surface the failure instead of dropping it
                Log.e(TAG, "stream transfer failed", e);
            } finally {
                try {
                    in.close();
                } catch (IOException e) {
                    Log.e(TAG, "failed to close the input stream", e);
                }
                try {
                    out.close();
                } catch (IOException e) {
                    Log.e(TAG, "failed to close the output stream", e);
                }
            }
        });
    }
}
