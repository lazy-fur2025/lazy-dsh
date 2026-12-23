package dev.dsh.remote.sandbox.broker;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.Bundle;
import android.os.IBinder;
import android.os.Parcel;
import android.os.Process;
import android.view.MotionEvent;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.util.Log;
import dev.dsh.remote.sandbox.Wire;
import java.util.UUID;

public final class BrokerActivity extends Activity {
    private TextView details;
    private ServiceConnection sameUidBinding;
    private UUID foregroundSession;
    private Thread tlsWorker;
    private volatile LoopbackTlsProbe tlsProbe;
    private TlsR1 r1;
    private final java.util.concurrent.ExecutorService keyWorker = java.util.concurrent.Executors.newSingleThreadExecutor();

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        if (android.os.Build.VERSION.SDK_INT >= 31) getWindow().setHideOverlayWindows(true);
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(16, 72, 16, 24);
        details = new TextView(this);
        details.setText("Independent Broker test APK. No screen or remote controls.");
        addButton(layout, "Run disposable Keystore and same-UID checks", this::testKeystore);
        addButton(layout, "Show test TLS public certificate", this::publicCertificate);
        addButton(layout, "Verify TLS on the emulator loopback", this::startTlsProbe);
        if (TlsFixture.R1) {
            r1 = new TlsR1(this);
            addButton(layout, "R1 prepare TLS experiment keys", () -> startR1(false));
            addButton(layout, "R1 run TLS diagnostic matrix", () -> startR1(true));
        }
        layout.addView(details);
        setContentView(layout);
    }

    private void addButton(LinearLayout layout, String label, Runnable action) {
        Button button = new Button(this);
        button.setText(label);
        button.setFilterTouchesWhenObscured(true);
        button.setOnTouchListener((view, event) ->
            (event.getFlags() & MotionEvent.FLAG_WINDOW_IS_PARTIALLY_OBSCURED) != 0);
        button.setOnClickListener(view -> {
            if (foregroundSession != null && hasWindowFocus()) action.run();
        });
        layout.addView(button);
    }

    @Override public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus && foregroundSession == null) foregroundSession = UUID.randomUUID();
        if (!hasFocus) closeForeground();
    }

    @Override protected void onPause() {
        closeForeground();
        super.onPause();
    }

    @Override protected void onDestroy() {
        keyWorker.shutdownNow();
        super.onDestroy();
    }

    private void publicCertificate() {
        UUID current = foregroundSession;
        keyWorker.execute(() -> {
            try {
                TestKey.provision();
                String der = android.util.Base64.encodeToString(TestKey.entry().getCertificate().getEncoded(), android.util.Base64.NO_WRAP);
                runOnUiThread(() -> {
                    if (current.equals(foregroundSession) && hasWindowFocus()) {
                        // This is the public test certificate, never private key material.
                        report("TLS_TEST_PUBLIC_DER " + der);
                    }
                });
            } catch (Exception ex) {
                runOnUiThread(() -> {
                    if (current.equals(foregroundSession)) report("P3-A01 PROVISION_ERROR " + ex.getClass().getSimpleName());
                });
            }
        });
    }

    private void closeForeground() {
        foregroundSession = null;
        if (tlsProbe != null) tlsProbe.cancel();
        if (r1 != null) r1.cancel();
        if (sameUidBinding != null) {
            unbindService(sameUidBinding);
            sameUidBinding = null;
        }
    }

    private void testKeystore() {
        if (sameUidBinding != null) return;
        try {
            TestKey.provision();
            boolean localProof = TestKey.fixedProof();
            report("I06-A broker_fixed_proof=" + localProof + " uid=" + Process.myUid());
            if (!localProof) return;
        } catch (Exception ex) {
            report("I06-A ERROR " + ex.getClass().getSimpleName());
            return;
        }
        UUID current = foregroundSession;
        sameUidBinding = new ServiceConnection() {
            @Override public void onServiceConnected(ComponentName name, IBinder service) {
                if (!current.equals(foregroundSession)) return;
                Parcel data = Parcel.obtain();
                Parcel reply = Parcel.obtain();
                try {
                    data.writeInterfaceToken(Wire.SAME_UID);
                    if (!service.transact(Wire.QUERY, data, reply, 0)) throw new SecurityException("Probe not recognized");
                    reply.readException();
                    int uid = reply.readInt();
                    int pid = reply.readInt();
                    boolean proof = reply.readInt() == 1;
                    report("I06-A same_uid=" + (uid == Process.myUid()) + " distinct_pid=" + (pid != Process.myPid())
                        + " fixed_proof=" + proof);
                } catch (Exception ex) {
                    report("I06-A ERROR " + ex.getClass().getSimpleName());
                } finally {
                    data.recycle(); reply.recycle();
                    if (sameUidBinding != null) {
                        unbindService(sameUidBinding);
                        sameUidBinding = null;
                    }
                }
            }
            @Override public void onServiceDisconnected(ComponentName name) {
                report("I06-A control disconnected");
            }
        };
        if (!bindService(new Intent(this, SameUidProbe.class), sameUidBinding, Context.BIND_AUTO_CREATE)) {
            sameUidBinding = null;
            report("I06-A ERROR control could not bind");
        }
    }

    private void startR1(boolean runMatrix) {
        if (tlsWorker != null && tlsWorker.isAlive()) return;
        UUID current = foregroundSession;
        r1.resetCancellation();
        tlsWorker = new Thread(() -> {
            try {
                if (runMatrix) r1.runMatrix();
                else r1.prepareIdentities();
            } catch (Exception fault) {
                Log.e("RemoteTlsR1", "FATAL " + TlsR1.describe(fault));
            }
            runOnUiThread(() -> {
                if (current.equals(foregroundSession) && hasWindowFocus())
                    details.append("\nR1 run finished. Only diagnostic status was logged.");
            });
        }, "tls-r1");
        tlsWorker.start();
    }

    private void startTlsProbe() {
        if (tlsWorker != null && tlsWorker.isAlive()) return;
        if (!LoopbackTlsProbe.prepare()) {
            report("P3-A01 NOT RUN: this APK lacks an isolated TLS fixture");
            return;
        }
        UUID current = foregroundSession;
        var probe = new LoopbackTlsProbe(this);
        tlsProbe = probe;
        tlsWorker = new Thread(() -> {
            String outcome;
            try {
                outcome = probe.run();
            } catch (Exception ex) {
                outcome = "P3-A01 FAIL " + ex.getClass().getSimpleName() + " " + ex.getMessage();
            } finally {
                if (tlsProbe == probe) tlsProbe = null;
            }
            String value = outcome;
            runOnUiThread(() -> {
                if (current.equals(foregroundSession) && hasWindowFocus()) report(value);
            });
        }, "sandbox-tls");
        tlsWorker.start();
    }

    private void report(String event) {
        Log.i("RemoteSandbox", event);
        details.append("\n" + event);
    }
}
