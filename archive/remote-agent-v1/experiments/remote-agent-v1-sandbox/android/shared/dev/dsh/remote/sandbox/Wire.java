package dev.dsh.remote.sandbox;

public final class Wire {
    public static final String BROKER = "dev.dsh.remote.sandbox.broker";
    public static final String ENGINE = "dev.dsh.remote.sandbox.engine";
    public static final String KEY_ALIAS = "dsh.remote.sandbox.p256.v1";
    public static final String AVAILABILITY = BROKER + ".availability.v1";
    public static final String SAME_UID = BROKER + ".same-uid.v1";
    public static final int QUERY = android.os.IBinder.FIRST_CALL_TRANSACTION;
    private Wire() {}
}
