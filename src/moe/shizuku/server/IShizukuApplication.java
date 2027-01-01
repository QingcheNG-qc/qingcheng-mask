package moe.shizuku.server;

import android.os.Binder;
import android.os.Bundle;
import android.os.IBinder;
import android.os.IInterface;
import android.os.Parcel;
import android.os.RemoteException;

/** Minimal client-side view of Shizuku's IShizukuApplication callback. */
public interface IShizukuApplication extends IInterface {

    String DESCRIPTOR = "moe.shizuku.server.IShizukuApplication";

    void bindApplication(Bundle data) throws RemoteException;

    void dispatchRequestPermissionResult(int requestCode, Bundle data) throws RemoteException;

    void showPermissionConfirmation(int requestCode, int uid, String label, int userId)
            throws RemoteException;

    abstract class Stub extends Binder implements IShizukuApplication {

        public Stub() {
            attachInterface(this, DESCRIPTOR);
        }

        @Override
        public IBinder asBinder() {
            return this;
        }

        @Override
        protected boolean onTransact(int code, Parcel data, Parcel reply, int flags)
                throws RemoteException {
            if (code == INTERFACE_TRANSACTION) {
                reply.writeString(DESCRIPTOR);
                return true;
            }
            data.enforceInterface(DESCRIPTOR);
            if (code == 2) {
                bindApplication(data.readInt() != 0 ? Bundle.CREATOR.createFromParcel(data) : null);
                return true;
            }
            if (code == 3) {
                int requestCode = data.readInt();
                Bundle result = data.readInt() != 0 ? Bundle.CREATOR.createFromParcel(data) : null;
                dispatchRequestPermissionResult(requestCode, result);
                return true;
            }
            if (code == 10001) {
                showPermissionConfirmation(data.readInt(), data.readInt(), data.readString(),
                        data.readInt());
                reply.writeNoException();
                return true;
            }
            return super.onTransact(code, data, reply, flags);
        }

        private static class Proxy implements IShizukuApplication {
            private final IBinder remote;

            Proxy(IBinder remote) {
                this.remote = remote;
            }

            @Override
            public IBinder asBinder() {
                return remote;
            }

            @Override
            public void bindApplication(Bundle extras) throws RemoteException {
                Parcel data = Parcel.obtain();
                try {
                    data.writeInterfaceToken(DESCRIPTOR);
                    if (extras != null) {
                        data.writeInt(1);
                        extras.writeToParcel(data, 0);
                    } else {
                        data.writeInt(0);
                    }
                    remote.transact(2, data, null, IBinder.FLAG_ONEWAY);
                } finally {
                    data.recycle();
                }
            }

            @Override
            public void dispatchRequestPermissionResult(int requestCode, Bundle result)
                    throws RemoteException {
                Parcel data = Parcel.obtain();
                try {
                    data.writeInterfaceToken(DESCRIPTOR);
                    data.writeInt(requestCode);
                    if (result != null) {
                        data.writeInt(1);
                        result.writeToParcel(data, 0);
                    } else {
                        data.writeInt(0);
                    }
                    remote.transact(3, data, null, IBinder.FLAG_ONEWAY);
                } finally {
                    data.recycle();
                }
            }

            @Override
            public void showPermissionConfirmation(int requestCode, int uid, String label,
                                                   int userId) throws RemoteException {
                Parcel data = Parcel.obtain();
                Parcel reply = Parcel.obtain();
                try {
                    data.writeInterfaceToken(DESCRIPTOR);
                    data.writeInt(requestCode);
                    data.writeInt(uid);
                    data.writeString(label);
                    data.writeInt(userId);
                    remote.transact(10001, data, reply, 0);
                    reply.readException();
                } finally {
                    reply.recycle();
                    data.recycle();
                }
            }
        }
    }
}
