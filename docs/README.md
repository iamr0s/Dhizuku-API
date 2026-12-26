# Dhizuku API

English | [简体中文](README_zh_rCN.md) | [日本語](README_ja.md)

Dhizuku API is the api of [Dhizuku](https://github.com/iamr0s/Dhizuku).  
Used to share device owner from Dhizuku.

### Import

![Maven Central](https://img.shields.io/maven-central/v/io.github.iamr0s/Dhizuku-API)

```groovy
def dhizuku_version = "Version of API"
implementation "io.github.iamr0s:Dhizuku-API:$dhizuku_version"
```

### Initialize

Initialize the Dhizuku-API, call other API interfaces may throws an exception when initialization fails.

```java
Dhizuku.init(context); // return boolean
```

### Request Permission

Some API interfaces require permission to run.

```java

if (Dhizuku.isPermissionGranted()) return;

Dhizuku.requestPermission(new DhizukuRequestPermissionListener() {
    @Override
    public void onRequestPermission(int grantResult) throws RemoteException {
        if (grantResult == PackageManager.PERMISSION_GRANTED) {
            // do success code
        } else {
            // do failure code
        }
    }
});
```

### Check State

These never throw, so they are safe to use when deciding what UI to show.

```java
Dhizuku.init(context);

if (!Dhizuku.isAvailable()) {
    // Dhizuku is not installed, not activated, or not reachable
    return;
}

if (!Dhizuku.isPermissionGranted()) {
    // ask for the permission first
    return;
}

int version = Dhizuku.getVersionCodeOr(0);
```

| Method | Returns |
| --- | --- |
| `isInitialized()` | a live binder has already been obtained |
| `isAvailable()` | Dhizuku is installed, activated and reachable |
| `isPermissionGranted()` | this app may call the privileged APIs |
| `getVersionCodeOr(int)` | the server protocol version, or the fallback |
| `getVersionNameOr(String)` | the server api version name, or the fallback |

### UserService

A UserService runs your own code inside the device owner process, which is how you get
access to the full `DevicePolicyManager` without holding the permission yourself.

```java
DhizukuUserServiceArgs args = new DhizukuUserServiceArgs(
        new ComponentName(context, MyUserService.class));

Dhizuku.bindUserService(args, new ServiceConnection() {
    @Override
    public void onServiceConnected(ComponentName name, IBinder service) {
        IMyService remote = IMyService.Stub.asInterface(service);
    }

    @Override
    public void onServiceDisconnected(ComponentName name) {
    }
});
```

### Handle Start Failures

`bindUserService` only reports that the request reached the server. The service process
may still fail to start, which looks like a connection that never arrives. Pass an error
listener to be told about it.

```java
Dhizuku.bindUserService(args, connection, 15_000, (name, reason, cause) -> {
    switch (reason) {
        case DhizukuUserServiceError.TIMEOUT:
            // the service did not come up in time
            break;
        case DhizukuUserServiceError.START_FAILED:
            // the server could not start the service process
            break;
        case DhizukuUserServiceError.DIED:
            // the service was connected and then died
            break;
        case DhizukuUserServiceError.SERVER_DIED:
            // Dhizuku itself became unreachable
            break;
        case DhizukuUserServiceError.REJECTED:
            // the request was refused, for example by a missing permission
            break;
    }
});
```

Pass a timeout of `0` or less to disable it. A server older than api version 10 does not
report `START_FAILED`, so only the timeout applies there.

### Remote Process

Runs a command inside the device owner process.

```java
DhizukuRemoteProcess process = Dhizuku.newProcess(
        new String[]{"/system/bin/id"}, null, null);
process.waitFor();
```

### Binder Wrapper

Forwards every `transact` call to Dhizuku, so a hidden system service can be called with
the device owner identity.

```java
IBinder binder = Dhizuku.binderWrapper(
        ServiceManager.getService("device_policy"));
IDevicePolicyManager manager = IDevicePolicyManager.Stub.asInterface(binder);
```

### Delegated Scopes

```java
String[] scopes = Dhizuku.getDelegatedScopes();
Dhizuku.setDelegatedScopes(new String[]{"delegated_admin"});
```

### Lock Task Mode

`DeviceAdminReceiver.onLockTaskModeEntering` / `onLockTaskModeExiting` are only delivered
to the device owner. This API forwards them to your app. Requires api version 8 or newer.

```java
DhizukuLockTaskModeListener listener = new DhizukuLockTaskModeListener() {
    @Override
    public void onLockTaskModeChanged(boolean entering, String pkg) {
    }
};

Dhizuku.addLockTaskModeListener(listener);
Dhizuku.removeLockTaskModeListener(listener);
```

### CompletableFuture

The callback APIs above also have `CompletableFuture` variants.  
These are client-side only and work with older servers.

```java
Dhizuku.requestPermissionAsync().thenAccept(grantResult -> {
    if (grantResult == PackageManager.PERMISSION_GRANTED) {
        // do success code
    }
});

Dhizuku.bindUserServiceAsync(args, connection, 15_000)
        .thenAccept(service -> {
            IMyService remote = IMyService.Stub.asInterface(service);
        })
        .exceptionally(e -> {
            if (e.getCause() instanceof DhizukuUserServiceException) {
                int reason = ((DhizukuUserServiceException) e.getCause()).getReason();
                // one of the constants in DhizukuUserServiceError
            }
            return null;
        });

process.onExitAsync().thenAccept(exitCode -> {
    // the remote process exited
});
```

`requestPermissionAsync` completes with `PERMISSION_DENIED` on denial and on the 15 second timeout, so denial is a normal result.  
`bindUserServiceAsync` completes on the main thread and is a one-shot result: the `ServiceConnection` still receives disconnect callbacks, and `unbindUserService(connection)` detaches it as usual.  
Cancelling a future does not dismiss the permission dialog, unbind the service, or stop the remote process.  
Dependent stages run on the completing thread, so use `thenApplyAsync(..., executor)` for heavy work instead of relying on the common pool.

### Bugreport

Bugreport callbacks are only delivered to the device owner, so Dhizuku forwards the result to your app.  
Requires server api version 13 or newer, and the `com.rosan.dhizuku.permission.BUGREPORT` runtime permission (separate from the general permission, because bugreports contain sensitive logs).  
Declare it with `uses-permission` and request it at runtime before calling.

```java
Dhizuku.requestBugreportAsync().thenAccept(bugreport -> {
    String hash = bugreport.getHash();
    try (ParcelFileDescriptor fd = bugreport.getFileDescriptor()) {
        // read the bugreport file
    } catch (IOException e) {
    }
}).exceptionally(e -> {
    if (e.getCause() instanceof DhizukuBugreportException) {
        // collection failed, or the user declined to share it
    }
    return null;
});
```

A listener form (`addBugreportListener` + `requestBugreport`) is also available.  
Results are delivered only to the app that requested the bugreport.

### Security Logging

Security logs are retrieved by the server and pushed to registered listeners, because retrieving them consumes the batch.  
Requires server api version 13 or newer, and the `com.rosan.dhizuku.permission.SECURITY_LOG` runtime permission.  
Declare it with `uses-permission` and request it at runtime before calling.

```java
Dhizuku.addSecurityLogListener(new DhizukuSecurityLogListener() {
    @Override
    public void onSecurityLogsAvailable(List<SecurityLog.SecurityEvent> events) {
        // a batch of events; large batches arrive in several calls
    }
});
Dhizuku.setSecurityLoggingEnabled(true);
```

Logging is shared by the whole device and reference counted: it stays enabled while at least one app has requested it.  
`retrievePreRebootSecurityLogs()` returns the logs from before the last reboot without consuming anything.

### Direct Boot

Dhizuku works before the user unlocks the device after a reboot.  
The server starts on `LOCKED_BOOT_COMPLETED`, and its settings and permission records live in device-protected storage, so obtaining the binder with `init(context)` and calling privileged APIs as an already-approved app works in direct boot mode.

Two limits apply in that state: the permission request dialog can only be shown after unlock, so request permission beforehand; and a UserService runs inside your own app process, so your app must be `directBootAware` for it to start before unlock.

## Server package name

The server package is `com.rosan.dhizuku`, and the library manifest already declares its permissions and queries.  
To use a server built with a different package name, declare that package's `uses-permission` and `queries` entries in your own manifest, following the same naming (`<package>.permission.BUGREPORT`, `<package>.dhizuku_server.provider`, and so on).  
At runtime, `Dhizuku.getDhizukuComponent(context)` gives the server component and `DhizukuVariables.getPermissionBugreport(packageName)` etc. build the permission names.
