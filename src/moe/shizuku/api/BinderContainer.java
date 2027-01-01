package moe.shizuku.api;

import android.os.IBinder;
import android.os.Parcel;
import android.os.Parcelable;

/** Parcelable wrapper used by Shizuku-compatible managers to hand their binder to clients. */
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

    public IBinder binder;

    public BinderContainer(IBinder binder) {
        this.binder = binder;
    }

    private BinderContainer(Parcel source) {
        this.binder = source.readStrongBinder();
    }

    @Override
    public int describeContents() {
        return 0;
    }

    @Override
    public void writeToParcel(Parcel dest, int flags) {
        dest.writeStrongBinder(binder);
    }
}
