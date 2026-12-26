package com.rosan.dhizuku.aidl;

import android.os.Bundle;

oneway interface IDhizukuSecurityLogListener {
    void onSecurityLogsAvailable(in Bundle bundle);
}
