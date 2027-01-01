package moe.shizuku.server;

import android.os.Binder;
import android.os.IBinder;
import android.os.IInterface;
import android.os.Parcel;
import android.os.ParcelFileDescriptor;
import android.os.RemoteException;

/** Minimal client-side view of Shizuku's remote process (transaction IDs from upstream AIDL). */
public interface IRemoteProcess extends IInterface {

    String DESCRIPTOR = "moe.shizuku.server.IRemoteProcess";

    ParcelFileDescriptor getOutputStream() throws RemoteException;

    ParcelFileDescriptor getInputStream() throws RemoteException;

    ParcelFileDescriptor getErrorStream() throws RemoteException;

    int exitValue() throws RemoteException;

    int waitFor() throws RemoteException;

    boolean waitForTimeout(long timeout, String unit) throws RemoteException;

    void destroy() throws RemoteException;

    abstract class Stub extends Binder implements IRemoteProcess {

        public Stub() {
            attachInterface(this, DESCRIPTOR);
        }

        public static IRemoteProcess asInterface(IBinder obj) {
            return asInterface(obj, DESCRIPTOR);
        }

        /**
         * Stellar uses the same wire layout but its own interface token. Keeping the descriptor
         * injectable lets one proxy serve both managers without duplicating the AIDL code.
         */
        public static IRemoteProcess asInterface(IBinder obj, String descriptor) {
            if (obj == null) return null;
            String token = descriptor == null || descriptor.isEmpty() ? DESCRIPTOR : descriptor;
            IInterface local = obj.queryLocalInterface(token);
            if (local instanceof IRemoteProcess) return (IRemoteProcess) local;
            return new Proxy(obj, token);
        }

        @Override
        public IBinder asBinder() {
            return this;
        }

        private static class Proxy implements IRemoteProcess {
            private final IBinder remote;
            private final String token;

            Proxy(IBinder remote, String descriptor) {
                this.remote = remote;
                this.token = descriptor;
            }

            @Override
            public IBinder asBinder() {
                return remote;
            }

            private ParcelFileDescriptor stream(int transaction) throws RemoteException {
                Parcel data = Parcel.obtain();
                Parcel reply = Parcel.obtain();
                try {
                    data.writeInterfaceToken(token);
                    remote.transact(transaction, data, reply, 0);
                    reply.readException();
                    return reply.readInt() != 0
                            ? ParcelFileDescriptor.CREATOR.createFromParcel(reply) : null;
                } finally {
                    reply.recycle();
                    data.recycle();
                }
            }

            @Override
            public ParcelFileDescriptor getOutputStream() throws RemoteException {
                return stream(1);
            }

            @Override
            public ParcelFileDescriptor getInputStream() throws RemoteException {
                return stream(2);
            }

            @Override
            public ParcelFileDescriptor getErrorStream() throws RemoteException {
                return stream(3);
            }

            @Override
            public int exitValue() throws RemoteException {
                Parcel data = Parcel.obtain();
                Parcel reply = Parcel.obtain();
                try {
                    data.writeInterfaceToken(token);
                    remote.transact(5, data, reply, 0);
                    reply.readException();
                    return reply.readInt();
                } finally {
                    reply.recycle();
                    data.recycle();
                }
            }

            @Override
            public int waitFor() throws RemoteException {
                Parcel data = Parcel.obtain();
                Parcel reply = Parcel.obtain();
                try {
                    data.writeInterfaceToken(token);
                    remote.transact(4, data, reply, 0);
                    reply.readException();
                    return reply.readInt();
                } finally {
                    reply.recycle();
                    data.recycle();
                }
            }

            @Override
            public boolean waitForTimeout(long timeout, String unit) throws RemoteException {
                Parcel data = Parcel.obtain();
                Parcel reply = Parcel.obtain();
                try {
                    data.writeInterfaceToken(token);
                    data.writeLong(timeout);
                    data.writeString(unit);
                    remote.transact(8, data, reply, 0);
                    reply.readException();
                    return reply.readInt() != 0;
                } finally {
                    reply.recycle();
                    data.recycle();
                }
            }

            @Override
            public void destroy() throws RemoteException {
                Parcel data = Parcel.obtain();
                Parcel reply = Parcel.obtain();
                try {
                    data.writeInterfaceToken(token);
                    remote.transact(6, data, reply, 0);
                    reply.readException();
                } finally {
                    reply.recycle();
                    data.recycle();
                }
            }
        }
    }
}
