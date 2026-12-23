package engine;

import go.Seq;

public abstract class Engine {
    public static final String Version = "darknet-engine 1.1";

    static {
        Seq.touch();
        _init();
    }

    private Engine() {
    }

    private static native void _init();

    public static native Session start(long tunFd, long mtu, String addr4, String peer4, boolean fastPath) throws Exception;

    public static void touch() {
    }
}
