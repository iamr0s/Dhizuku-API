package com.rosan.dhizuku.shared;

import android.content.ComponentName;
import android.os.Binder;

import com.rosan.dhizuku.api.BuildConfig;

import java.util.Objects;

/**
 * Constants shared between the Dhizuku client and server.
 */
public class DhizukuVariables {
    /**
     * Version code of the server API this client was built against.
     */
    public static final int SERVER_VERSION_CODE = BuildConfig.SERVER_VERSION_CODE;

    /**
     * Version name of the server API this client was built against.
     */
    public static final String SERVER_VERSION_NAME = BuildConfig.SERVER_VERSION_NAME;

    /**
     * Version code of this client API.
     */
    public static final int CLIENT_VERSION_CODE = BuildConfig.CLIENT_VERSION_CODE;

    /**
     * Version name of this client API.
     */
    public static final String CLIENT_VERSION_NAME = BuildConfig.CLIENT_VERSION_NAME;

    /**
     * Package name of the official Dhizuku server.
     */
    public static final String OFFICIAL_PACKAGE_NAME = BuildConfig.SERVER_PACKAGE_NAME;

    /**
     * Package name of the official Dhizuku server.
     */
    public static final String PACKAGE_NAME = OFFICIAL_PACKAGE_NAME;

    /**
     * Device admin component of the official Dhizuku server.
     */
    public static final ComponentName OFFICIAL_COMPONENT_NAME = new ComponentName(OFFICIAL_PACKAGE_NAME, OFFICIAL_PACKAGE_NAME + ".server.DhizukuDAReceiver");

    /**
     * Device admin component of the official Dhizuku server.
     */
    public static final ComponentName COMPONENT_NAME = OFFICIAL_COMPONENT_NAME;

    /**
     * Permission guarding the official Dhizuku server API.
     */
    public static final String OFFICIAL_PERMISSION_API = OFFICIAL_PACKAGE_NAME + ".permission.API";

    /**
     * Permission guarding the official Dhizuku server API.
     */
    public static final String PERMISSION_API = OFFICIAL_PERMISSION_API;

    /**
     * Runtime permission required to request bugreports through the official Dhizuku server.
     */
    public static final String OFFICIAL_PERMISSION_BUGREPORT = OFFICIAL_PACKAGE_NAME + ".permission.BUGREPORT";

    /**
     * Runtime permission required to request bugreports.
     */
    public static final String PERMISSION_BUGREPORT = OFFICIAL_PERMISSION_BUGREPORT;

    /**
     * Runtime permission required to access security logs through the official Dhizuku server.
     */
    public static final String OFFICIAL_PERMISSION_SECURITY_LOG = OFFICIAL_PACKAGE_NAME + ".permission.SECURITY_LOG";

    /**
     * Runtime permission required to access security logs.
     */
    public static final String PERMISSION_SECURITY_LOG = OFFICIAL_PERMISSION_SECURITY_LOG;

    /**
     * Get the API permission name of the server in {@code packageName}.
     */
    public static String getPermissionApi(String packageName) {
        return packageName + ".permission.API";
    }

    /**
     * Get the bugreport permission name of the server in {@code packageName}.
     */
    public static String getPermissionBugreport(String packageName) {
        return packageName + ".permission.BUGREPORT";
    }

    /**
     * Get the security log permission name of the server in {@code packageName}.
     */
    public static String getPermissionSecurityLog(String packageName) {
        return packageName + ".permission.SECURITY_LOG";
    }

    /**
     * Get the content provider authority of the server in {@code packageName}.
     */
    public static String getProviderAuthorityName(String packageName) {
        if (Objects.equals(packageName, OFFICIAL_PACKAGE_NAME))
            /**
             * Package name of the official Dhizuku server.
             */
            return OFFICIAL_PACKAGE_NAME + ".server.provider";
        else return packageName + ".dhizuku_server.provider";
    }

    /**
     * Get the permission request action of the server in {@code packageName}.
     */
    public static String getActionRequestPermission(String packageName) {
        if (Objects.equals(packageName, OFFICIAL_PACKAGE_NAME))
            /**
             * Package name of the official Dhizuku server.
             */
            return OFFICIAL_PACKAGE_NAME + ".action.request.permission";
        else return packageName + ".action.REQUEST_DHIZUKU_PERMISSION";
    }

    /**
     * Binder descriptor of the Dhizuku server.
     */
    public static final String BINDER_DESCRIPTOR = OFFICIAL_PACKAGE_NAME + ".server";

    /**
     * Provider method used to hand the client binder to the server.
     */
    public static final String PROVIDER_METHOD_CLIENT = "client";

    /**
     * Intent extra carrying the client binder.
     */
    public static final String EXTRA_CLIENT = "client";

    /**
     * Bundle key carrying the server binder.
     */
    public static final String PARAM_DHIZUKU_BINDER = "dhizuku_binder";

    /**
     * Bundle key carrying the client uid.
     */
    public static final String PARAM_CLIENT_UID = "uid";

    /**
     * Bundle key carrying the permission request listener binder.
     */
    public static final String PARAM_CLIENT_REQUEST_PERMISSION_BINDER = "request_permission_binder";

    /**
     * Bundle key carrying the requested permissions.
     */
    public static final String PARAM_CLIENT_REQUEST_PERMISSIONS = "request_permissions";

    /**
     * Bundle key carrying the user service component.
     */
    public static final String PARAM_COMPONENT = "component";

    /**
     * Bundle key carrying security log events.
     */
    public static final String PARAM_SECURITY_LOG_EVENTS = "security_log_events";

    /**
     * Transaction code reserved for remote binder transactions.
     */
    public static final int TRANSACT_CODE_REMOTE_BINDER = Binder.FIRST_CALL_TRANSACTION + 10;
}
