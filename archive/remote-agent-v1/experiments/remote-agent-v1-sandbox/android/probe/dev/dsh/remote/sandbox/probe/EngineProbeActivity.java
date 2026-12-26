package dev.dsh.remote.sandbox.probe;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.Bundle;
import android.os.IBinder;
import android.os.Parcel;
import android.os.Process;
import android.util.Log;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import dev.dsh.remote.sandbox.Wire;
import java.security.KeyStore;

public final class EngineProbeActivity extends Activity {
    private TextView result;
    private ServiceConnection binding;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(16, 72, 16, 24);
        Button button = new Button(this);
        button.setText("Run isolated UID and Binder probes");
        button.setOnClickListener(view -> runProbes());
        result = new TextView(this);
        result.setText("Run after the Broker creates its disposable key.");
        box.addView(button);
        box.addView(result);
        setContentView(box);
    }

    private void runProbes() {
        if (binding != null) return;
        boolean keyAbsent = false;
        try {
            KeyStore local = KeyStore.getInstance("AndroidKeyStore");
            local.load(null);
            keyAbsent = !local.containsAlias(Wire.KEY_ALIAS) && local.getEntry(Wire.KEY_ALIAS, null) == null;
        } catch (Exception ex) {
            report("PROBE_ERROR " + ex.getClass().getSimpleName());
        }
        report("I06-B alias_absent=" + keyAbsent + " caller_uid=" + Process.myUid());

        // This non-exported service must deny any cross-package caller. A visible service
        // handle or completed binding would make this probe fail.
        boolean privateRejected;
        ServiceConnection privateBinding = new ServiceConnection() {
            @Override public void onServiceConnected(ComponentName component, IBinder service) {}
            @Override public void onServiceDisconnected(ComponentName component) {}
        };
        try {
            Intent privateIntent = new Intent().setClassName(Wire.BROKER, Wire.BROKER + ".SameUidProbe");
            boolean bound = bindService(privateIntent, privateBinding, Context.BIND_AUTO_CREATE);
            privateRejected = !bound;
            if (bound) unbindService(privateBinding);
        } catch (SecurityException expected) {
            privateRejected = true;
        }
        report("I06-B private_service_denied=" + privateRejected);

        final boolean isEngine = getPackageName().equals(Wire.ENGINE);
        binding = new ServiceConnection() {
            @Override public void onServiceConnected(ComponentName component, IBinder service) {
                Parcel data = Parcel.obtain();
                Parcel reply = Parcel.obtain();
                boolean allowed = false;
                boolean explicitDenial = false;
                try {
                    data.writeInterfaceToken(Wire.AVAILABILITY);
                    if (service.transact(Wire.QUERY, data, reply, 0)) {
                        reply.readException();
                        allowed = "SANDBOX_ONLY".equals(reply.readString()) && reply.dataAvail() == 0;
                    }
                } catch (SecurityException denied) {
                    explicitDenial = true;
                } catch (Exception fault) {
                    report("PROBE_ERROR " + fault.getClass().getSimpleName());
                } finally {
                    data.recycle();
                    reply.recycle();
                }
                report("I06-C package=" + getPackageName() + " allowed=" + allowed
                    + " rejected=" + explicitDenial + " expected=" + (isEngine ? "allow-static-only" : "deny"));
                Parcel request = Parcel.obtain();
                Parcel response = Parcel.obtain();
                try {
                    request.writeInterfaceToken(Wire.AVAILABILITY);
                    boolean handled = service.transact(Wire.QUERY + 1, request, response, 0);
                    report("B1-03 unregistered_operation_rejected=" + !handled);
                } catch (Exception fault) {
                    report("PROBE_ERROR " + fault.getClass().getSimpleName());
                } finally {
                    request.recycle(); response.recycle();
                }
                clearBinding();
            }
            @Override public void onServiceDisconnected(ComponentName component) {
                report("B1-IPC disconnected");
                clearBinding();
            }
        };
        Intent target = new Intent().setClassName(Wire.BROKER, Wire.BROKER + ".AvailabilityService");
        boolean bound = bindService(target, binding, Context.BIND_AUTO_CREATE);
        if (!bound) {
            binding = null;
            report("PROBE_ERROR sandbox availability service not bound");
        }
    }

    private void report(String value) {
        Log.i("RemoteSandbox", value);
        result.append("\n" + value);
    }

    private void clearBinding() {
        if (binding != null) {
            unbindService(binding);
            binding = null;
        }
    }

    @Override protected void onDestroy() {
        clearBinding();
        super.onDestroy();
    }
}
