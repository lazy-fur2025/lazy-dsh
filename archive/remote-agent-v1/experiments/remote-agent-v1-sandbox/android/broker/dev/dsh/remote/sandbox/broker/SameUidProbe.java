package dev.dsh.remote.sandbox.broker;

import android.app.Service;
import android.content.Intent;
import android.os.Binder;
import android.os.IBinder;
import android.os.Parcel;
import android.os.Process;
import dev.dsh.remote.sandbox.Wire;

public final class SameUidProbe extends Service {
    private final Binder control = new Binder() {
        @Override protected boolean onTransact(int code, Parcel data, Parcel reply, int flags) {
            if (code != Wire.QUERY || reply == null) return false;
            data.enforceInterface(Wire.SAME_UID);
            if (Binder.getCallingUid() != Process.myUid() || data.dataAvail() != 0)
                throw new SecurityException("Same UID platform test only");
            boolean success;
            try {
                success = TestKey.fixedProof();
            } catch (Exception ex) {
                success = false;
            }
            reply.writeNoException();
            reply.writeInt(Process.myUid());
            reply.writeInt(Process.myPid());
            reply.writeInt(success ? 1 : 0);
            return true;
        }
    };

    @Override public IBinder onBind(Intent intent) {
        return control;
    }
}
