package com.qingcheng.mask;

import android.content.BroadcastReceiver;
import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.pm.ProviderInfo;
import android.database.Cursor;
import android.net.Uri;
import android.os.Binder;
import android.os.Build;
import android.os.Bundle;
import android.os.IBinder;

import moe.shizuku.api.BinderContainer;

/**
 * Shizuku / Stellar compatible binder endpoint.
 *
 * External privilege tools discover apps through this exported provider and call
 * {@code sendBinder} (or {@code sendUserService}) with their service binder. The local bridge
 * then borrows the already-elevated shell only after its own {@code id -u} probe succeeds.
 *
 * Both parcelable wrappers are accepted because 月虹 uses {@code com.stellar.api.BinderContainer}
 * with field {@code e}, while Shizuku uses {@code moe.shizuku.api.BinderContainer} with field
 * {@code binder}. The provider is exported and non-multiprocess as required by both managers'
 * attachInfo checks.
 */
public class ShizukuProvider extends ContentProvider {

    static final String ACTION_BINDER_RECEIVED = "moe.shizuku.api.action.BINDER_RECEIVED";

    private static final String EXTRA_BINDER =
            "moe.shizuku.privileged.api.intent.extra.BINDER";
    private static final String STELLAR_EXTRA_BINDER =
            "roro.stellar.manager.intent.extra.BINDER";

    private static final String METHOD_GET_BINDER = "getBinder";
    private static final String METHOD_SEND_BINDER = "sendBinder";
    private static final String METHOD_SEND_USER_SERVICE = "sendUserService";

    private static final ClassLoader WRAPPER_LOADER =
            com.stellar.api.BinderContainer.class.getClassLoader();

    private BroadcastReceiver binderReceiver;
    private String authority = "";

    @Override
    public void attachInfo(Context context, ProviderInfo info) {
        super.attachInfo(context, info);
        if (info == null || !info.exported || info.multiprocess) {
            throw new IllegalStateException(
                    "ShizukuProvider must be exported=true and multiprocess=false");
        }
        authority = info.authority == null ? "" : info.authority;
    }

    @Override
    public boolean onCreate() {
        Context context = getContext();
        if (context == null) return false;
        binderReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context c, Intent intent) {
                if (intent == null || !trustedSender(getSentFromUid())) return;
                intent.setExtrasClassLoader(WRAPPER_LOADER);
                IBinder binder = stellarBinder(intent.getExtras());
                boolean stellar = binder != null;
                if (binder == null) binder = shizukuBinder(intent.getExtras());
                if (binder != null) {
                    ShizukuBridge.onBinderReceived(binder, c.getPackageName(), stellar);
                }
            }
        };
        IntentFilter filter = new IntentFilter(ACTION_BINDER_RECEIVED);
        try {
            if (Build.VERSION.SDK_INT >= 33) {
                context.registerReceiver(binderReceiver, filter, Context.RECEIVER_EXPORTED);
            } else {
                context.registerReceiver(binderReceiver, filter);
            }
        } catch (Exception ignored) {
            binderReceiver = null;
        }
        ShizukuBridge.init(context);
        return true;
    }

    @Override
    public void shutdown() {
        if (binderReceiver != null) {
            try {
                getContext().unregisterReceiver(binderReceiver);
            } catch (Exception ignored) {
            }
            binderReceiver = null;
        }
        super.shutdown();
    }

    /**
     * A push broadcast is only an internal multi-process notification in the official Shizuku
     * protocol; the real `sendBinder` hand-off arrives as a direct provider `call()` and is
     * authenticated by Binder.getCallingUid() in trustedCaller(). Broadcast sender identity is
     * unavailable to ordinary apps below API 34, so fail closed instead of accepting a binder
     * from an arbitrary app. This provider is single-process, so no legitimate push is lost.
     */
    private boolean trustedSender(int senderUid) {
        if (Build.VERSION.SDK_INT < 34) return false;
        Context c = getContext();
        return c != null && senderUid == c.getApplicationInfo().uid;
    }

    /**
     * Only trusted callers may hand us a binder or read ours. Root/shell (uid 0/2000) covers the
     * DF/GhostLock fallback documented in the project; Shizuku/Stellar managers are recognised by
     * the API permission they define. An arbitrary app must never inject a fake privileged binder
     * or retrieve the borrowed one through this exported provider.
     */
    private boolean trustedCaller() {
        Context c = getContext();
        if (c == null) return false;
        int uid = Binder.getCallingUid();
        if (uid == 0 || uid == 2000 || uid == c.getApplicationInfo().uid) return true;
        return c.checkCallingPermission("moe.shizuku.manager.permission.API")
                == PackageManager.PERMISSION_GRANTED
                || c.checkCallingPermission("moe.shizuku.manager.permission.API_V23")
                == PackageManager.PERMISSION_GRANTED;
    }

    @Override
    public Bundle call(String method, String arg, Bundle extras) {
        if (method == null || !trustedCaller()) return null;
        Bundle in = extras == null ? new Bundle() : extras;
        in.setClassLoader(WRAPPER_LOADER);
        Bundle result = new Bundle();

        if (METHOD_SEND_BINDER.equals(method) || METHOD_SEND_USER_SERVICE.equals(method)) {
            IBinder binder = stellarBinder(in);
            boolean stellar = binder != null;
            if (binder == null) binder = shizukuBinder(in);
            if (binder != null) {
                ShizukuBridge.onBinderReceived(binder,
                        getContext() == null ? null : getContext().getPackageName(), stellar);
            }
            return result;
        }

        if (METHOD_GET_BINDER.equals(method)) {
            IBinder binder = ShizukuBridge.binder();
            if (binder == null || !binder.pingBinder()) return null;
            if (authority.endsWith(".stellar")) {
                result.putParcelable(STELLAR_EXTRA_BINDER,
                        new com.stellar.api.BinderContainer(binder));
            } else if (authority.endsWith(".shizuku")) {
                result.putParcelable(EXTRA_BINDER, new BinderContainer(binder));
            } else {
                result.putParcelable(STELLAR_EXTRA_BINDER,
                        new com.stellar.api.BinderContainer(binder));
                result.putParcelable(EXTRA_BINDER, new BinderContainer(binder));
            }
            return result;
        }
        return result;
    }

    private static IBinder shizukuBinder(Bundle extras) {
        if (extras == null) return null;
        try {
            extras.setClassLoader(WRAPPER_LOADER);
            Object value = extras.getParcelable(EXTRA_BINDER);
            if (value instanceof BinderContainer) {
                BinderContainer container = (BinderContainer) value;
                return container.binder;
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static IBinder stellarBinder(Bundle extras) {
        if (extras == null) return null;
        try {
            extras.setClassLoader(WRAPPER_LOADER);
            Object value = extras.getParcelable(STELLAR_EXTRA_BINDER);
            if (value instanceof com.stellar.api.BinderContainer) {
                return ((com.stellar.api.BinderContainer) value).e;
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    @Override
    public String getType(Uri uri) {
        return null;
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] args, String sort) {
        return null;
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        return null;
    }

    @Override
    public int delete(Uri uri, String selection, String[] args) {
        return 0;
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] args) {
        return 0;
    }
}
