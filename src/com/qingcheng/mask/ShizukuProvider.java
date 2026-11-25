package com.qingcheng.mask;

import android.content.BroadcastReceiver;
import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.IBinder;

import moe.shizuku.api.BinderContainer;

/**
 * Shizuku-compatible binder endpoint.
 *
 * External privilege tools such as 月虹 / Stellar discover apps through this provider and call
 * {@code sendBinder}. Once the manager has handed over its binder, Shell can ask it for a process
 * running with the shell credential that the external tool already elevated.
 */
public class ShizukuProvider extends ContentProvider {

    static final String ACTION_BINDER_RECEIVED = "moe.shizuku.api.action.BINDER_RECEIVED";
    private static final String EXTRA_BINDER = "moe.shizuku.privileged.api.intent.extra.BINDER";
    private static final String METHOD_GET_BINDER = "getBinder";
    private static final String METHOD_SEND_BINDER = "sendBinder";

    private BroadcastReceiver binderReceiver;

    @Override
    public boolean onCreate() {
        Context context = getContext();
        if (context == null) return false;
        binderReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context c, Intent intent) {
                BinderContainer container = intent.getParcelableExtra(EXTRA_BINDER);
                if (container != null && container.binder != null) {
                    ShizukuBridge.onBinderReceived(container.binder, c.getPackageName());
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

    @Override
    public Bundle call(String method, String arg, Bundle extras) {
        if (extras == null) return null;
        extras.setClassLoader(BinderContainer.class.getClassLoader());
        Bundle result = new Bundle();
        if (METHOD_SEND_BINDER.equals(method)) {
            BinderContainer container = extras.getParcelable(EXTRA_BINDER);
            if (container != null && container.binder != null) {
                Context context = getContext();
                ShizukuBridge.onBinderReceived(container.binder,
                        context == null ? null : context.getPackageName());
            }
            return result;
        }
        if (METHOD_GET_BINDER.equals(method)) {
            IBinder binder = ShizukuBridge.binder();
            if (binder == null || !binder.pingBinder()) return null;
            result.putParcelable(EXTRA_BINDER, new BinderContainer(binder));
            return result;
        }
        return result;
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
