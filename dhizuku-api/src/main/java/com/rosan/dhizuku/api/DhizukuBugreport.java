package com.rosan.dhizuku.api;

import android.os.ParcelFileDescriptor;

/**
 * A shared bugreport, delivered through the future returned by
 * {@link Dhizuku#requestBugreportAsync()}.
 */
public class DhizukuBugreport {
    private final String hash;

    private final ParcelFileDescriptor fileDescriptor;

    /**
     * Create a bugreport result. The caller owns {@code fileDescriptor} and must close it.
     */
    public DhizukuBugreport(String hash, ParcelFileDescriptor fileDescriptor) {
        this.hash = hash;
        this.fileDescriptor = fileDescriptor;
    }

    /**
     * @return SHA-256 hash of the bugreport file.
     */
    public String getHash() {
        return hash;
    }

    /**
     * @return read-only file descriptor of the bugreport. The receiver owns it
     * and must close it.
     */
    public ParcelFileDescriptor getFileDescriptor() {
        return fileDescriptor;
    }
}
