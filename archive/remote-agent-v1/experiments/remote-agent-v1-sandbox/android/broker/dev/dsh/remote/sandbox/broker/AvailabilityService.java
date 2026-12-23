package dev.dsh.remote.sandbox.broker;

import android.app.Service;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.os.Binder;
import android.os.IBinder;
import android.os.Parcel;
import android.os.Process;
import android.os.UserHandle;
import dev.dsh.remote.sandbox.Wire;
import java.security.MessageDigest;
import java.util.Arrays;

public final class AvailabilityService extends Service {
    private final Binder query = new Binder() {
        @Override protected boolean onTransact(int code, Parcel data, Parcel reply, int flags) {
            if (code != Wire.QUERY || reply == null) return false;
            data.enforceInterface(Wire.AVAILABILITY);
            int actualUid = Binder.getCallingUid();
            if (data.dataAvail() != 0 || !allowed(actualUid))
                throw new SecurityException("Static sandbox availability denied");
            reply.writeNoException();
            reply.writeString("SANDBOX_ONLY");
            return true;
        }
    };

    @Override public IBinder onBind(Intent intent) {
        return query;
    }

    @SuppressWarnings("deprecation")
    private boolean allowed(int uid) {
        if (uid == Process.myUid() || !UserHandle.getUserHandleForUid(uid).equals(Process.myUserHandle()))
            return false;

        PackageManager manager = getPackageManager();
        if (!Arrays.equals(new String[] { Wire.ENGINE }, manager.getPackagesForUid(uid)))
            return false;

        try {
            PackageInfo caller = manager.getPackageInfo(Wire.ENGINE, PackageManager.GET_SIGNING_CERTIFICATES);
            PackageInfo broker = manager.getPackageInfo(getPackageName(), PackageManager.GET_SIGNING_CERTIFICATES);
            if (caller.applicationInfo == null || caller.applicationInfo.uid != uid
                    || caller.sharedUserId != null || broker.sharedUserId != null
                    || caller.signingInfo == null || broker.signingInfo == null)
                return false;

            Signature[] actual = caller.signingInfo.getApkContentsSigners();
            Signature[] expected = broker.signingInfo.getApkContentsSigners();
            // The generated fixture signer is unique to this experiment. Do not accept past signers.
            return actual != null && expected != null && actual.length == 1 && expected.length == 1
                && MessageDigest.isEqual(actual[0].toByteArray(), expected[0].toByteArray());
        } catch (PackageManager.NameNotFoundException | SecurityException ex) {
            return false;
        }
    }
}
