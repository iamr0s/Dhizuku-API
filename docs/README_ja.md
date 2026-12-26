# Dhizuku API

[English](README.md) | [简体中文](README_zh_rCN.md) | 日本語

**Dhizuku API** は [**Dhizuku**](https://github.com/iamr0s/Dhizuku) の API です。

## 導入

![Maven Central](https://img.shields.io/maven-central/v/io.github.iamr0s/Dhizuku-API)

```Groovy
def dhizuku_api = "Version of Dhizuku-API"
implementation "io.github.iamr0s:Dhizuku-API:$dhizuku_api"
```

[バージョンカタログ](https://docs.gradle.org/current/userguide/version_catalogs.html) を使用する際は、次の様に書いてください：

`gradle/libs.versions.toml`
```TOML
[versions]
dhizuku-api = "Version of Dhizuku-API"
[libraries]
dhizuku-api = { group = "io.github.iamr0s", name = "Dhizuku-API", version.ref = "dhizuku.api" }
```
`project/build.gradle`
```Groovy
implementation(libs.dhizuku.api)
```

## 連携

現時点では、**AndroidManifest**.xml にサービスの使用権限を宣言する必要はありません。  
しかし、権限名は、`DhizukuVariables.PERMISSION_API` に予約されています。

## 初期化

**Dhizuku-API** を初期化するには、次のコードを実行します：

```Java
Dhizuku.init(context); // return boolean
```

> [!TIP]
> 初期化に失敗した場合 (**Dhizuku** が存在しないか有効化されていない場合)、他の API を呼び出すとエラーが発生します。

Context は必須では無いので、引数は空(**null** ではなく何も入れない)でも動作します。

## 権限の要求

一部の API では実行権限が必要です。

```Java
if (Dhizuku.isPermissionGranted()) return;

Dhizuku.requestPermission(new DhizukuRequestPermissionListener() {
    @Override
    public void onRequestPermission(int grantResult) throws RemoteException {
        if (grantResult == PackageManager.PERMISSION_GRANTED) {
            ComponentName component = Dhizuku.getOwnerComponent(); // Dhizuku アプリの DeviceAdminReceiver
            // 権限昇格成功時のコード
            Toast.makeText(this, "権限は昇格されました", Toast.LENGTH_SHORT).show;
        } else {
            // 権限昇格失敗時のコード
            Toast.makeText(this, "権限の昇格に失敗しました", Toast.LENGTH_SHORT).show;
        }
    }
});
```

## CompletableFuture

コールバック形式の API には `CompletableFuture` 版もあります。  
クライアント側のみの変更で、古いサーバーでも動作します。

```Java
Dhizuku.requestPermissionAsync().thenAccept(grantResult -> {
    if (grantResult == PackageManager.PERMISSION_GRANTED) {
        // 権限昇格成功時のコード
    }
});

Dhizuku.bindUserServiceAsync(args, connection, 15_000)
        .thenAccept(service -> {
            IMyService remote = IMyService.Stub.asInterface(service);
        })
        .exceptionally(e -> {
            if (e.getCause() instanceof DhizukuUserServiceException) {
                int reason = ((DhizukuUserServiceException) e.getCause()).getReason();
                // DhizukuUserServiceError の定数のいずれか
            }
            return null;
        });

process.onExitAsync().thenAccept(exitCode -> {
    // リモートプロセスが終了した
});
```

`requestPermissionAsync` は拒否時も15秒のタイムアウト時も `PERMISSION_DENIED` で正常完了します。  
`bindUserServiceAsync` はメインスレッドで完了する一回限りの結果で、切断通知は `ServiceConnection` に届き、 `unbindUserService(connection)` も通常通り使えます。  
future をキャンセルしても、権限ダイアログは閉じず、サービスの unbind やリモートプロセスの停止も行われません。  
依存ステージは完了スレッドで実行されるため、重い処理は `thenApplyAsync(..., executor)` を使ってください。

## バグレポート

バグレポートのコールバックはDevice Ownerにしか届かないため、Dhizukuが結果を転送します。  
サーバーAPIバージョン13以上と、 `uses-permission` に `com.rosan.dhizuku.permission.BUGREPORT` （機微なログを含むため、通常の権限とは別）が必要です。  
呼び出し前に実行時許可を取ってください。

```Java
Dhizuku.requestBugreportAsync().thenAccept(bugreport -> {
    String hash = bugreport.getHash();
    try (ParcelFileDescriptor fd = bugreport.getFileDescriptor()) {
        // バグレポートファイルを読む
    } catch (IOException e) {
    }
}).exceptionally(e -> {
    if (e.getCause() instanceof DhizukuBugreportException) {
        // 収集失敗、またはユーザーが共有を拒否した
    }
    return null;
});
```

listener形式（ `addBugreportListener` + `requestBugreport` ）もあります。  
結果は要求したアプリにだけ届きます。

## セキュリティログ

セキュリティログは取得するとバッチを消費するため、サーバーが取得して登録済みlistenerへpushします。  
サーバーAPIバージョン13以上と、 `uses-permission` に `com.rosan.dhizuku.permission.SECURITY_LOG` が必要です。  
呼び出し前に実行時許可を取ってください。

```Java
Dhizuku.addSecurityLogListener(new DhizukuSecurityLogListener() {
    @Override
    public void onSecurityLogsAvailable(List<SecurityLog.SecurityEvent> events) {
        // イベントのバッチ。大きい場合は複数回に分かれて届く
    }
});
Dhizuku.setSecurityLoggingEnabled(true);
```

ログ記録は端末全体で共有され、参照カウント方式です。  
要求しているアプリが1つでもある間は有効なままになります。  
`retrievePreRebootSecurityLogs()` は前回再起動前のログを、消費せずに取得します。

## Direct Boot

Dhizukuは再起動後、ユーザーがロック解除する前でも動作します。  
サーバーは `LOCKED_BOOT_COMPLETED` で起動し、設定と権限レコードはdevice-protected storageにあるため、 `init(context)` でのbinder取得と、許可済みアプリからの特権API呼び出しはDirect Boot中でも可能です。

制限が2つあります。  
権限要求ダイアログはロック解除後にしか表示できないため、権限は事前に取得しておくこと。  
UserServiceは自分のアプリプロセス内で動くため、ロック解除前に起動するには自分のアプリが `directBootAware` であることが必要です。

## サーバーのパッケージ名

サーバーのパッケージ名は `com.rosan.dhizuku` で、その権限とqueriesはライブラリのmanifestに宣言済みです。  
別のパッケージ名でビルドしたサーバーを使う場合は、同じ命名（ `<package>.permission.BUGREPORT` 、 `<package>.dhizuku_server.provider` など）で、そのパッケージ向けの `uses-permission` と `queries` を自分のmanifestに宣言してください。  
実行時は `Dhizuku.getDhizukuComponent(context)` でサーバーのコンポーネントが取れ、権限名は `DhizukuVariables.getPermissionBugreport(packageName)` などで組み立てられます。
