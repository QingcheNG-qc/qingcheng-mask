package com.stellar.api;

import android.os.IBinder;
import android.os.Parcel;
import android.os.Parcelable;

/**
 * Parcelable wrapper used by 月虹 / Stellar to hand its privileged service binder to clients.
 *
 * The field is intentionally named {@code e}: that is the name used by the Stellar API, and the
 * remote manager unmarshals the same class from its own process.
 */
public class BinderContainer implements Parcelable {

    public static final Parcelable.Creator<BinderContainer> CREATOR =
            new Parcelable.Creator<BinderContainer>() {
                @Override
                public BinderContainer createFromParcel(Parcel source) {
                    return new BinderContainer(source);
                }

                @Override
                public BinderContainer[] newArray(int size) {
                    return new BinderContainer[size];
                }
            };

    public IBinder e;

    public BinderContainer(IBinder binder) {
        this.e = binder;
    }

    private BinderContainer(Parcel source) {
        this.e = source.readStrongBinder();
    }

    @Override
    public int describeContents() {
        return 0;
    }

    @Override
    public void writeToParcel(Parcel dest, int flags) {
        dest.writeStrongBinder(e);
    }
}
