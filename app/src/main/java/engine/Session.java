package engine;

import go.Seq;
import java.util.Arrays;

public final class Session implements Seq.Proxy {
    private final int refnum;

    static {
        Engine.touch();
    }

    public Session(int refnum) {
        this.refnum = refnum;
        Seq.trackGoRef(refnum, this);
    }

    public Session() {
        int ref = __New();
        this.refnum = ref;
        Seq.trackGoRef(ref, this);
    }

    private static native int __New();

    @Override
    public final int incRefnum() {
        Seq.incGoRef(this.refnum, this);
        return this.refnum;
    }

    public native String congestion();

    public native boolean enableIPv6(String addr6, String peer6);

    public native long fastBytesDown();

    public native long fastBytesUp();

    public native boolean fastPath6Active();

    public native boolean fastPathActive();

    public native void setBlocked(boolean blocked);

    public native void setCongestion(String alg);

    public native void setNetwork(long handle);

    public native void setNetworks(String handlesCsv);

    public native String stats();

    public native void stop();

    public native boolean udpRelayActive();

    @Override
    public boolean equals(Object o) {
        return o instanceof Session;
    }

    @Override
    public int hashCode() {
        return Arrays.hashCode(new Object[0]);
    }

    @Override
    public String toString() {
        return "Session{}";
    }
}
