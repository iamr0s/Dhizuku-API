package com.rosan.dhizuku.aidl;

import android.os.ParcelFileDescriptor;

oneway interface IDhizukuBugreportListener {
    void onBugreportShared(String hash, in ParcelFileDescriptor fd);

    void onBugreportFailed(int reason);

    void onBugreportSharingDeclined();
}
