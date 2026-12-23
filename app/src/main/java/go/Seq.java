package go;

import android.content.Context;
import java.lang.ref.PhantomReference;
import java.lang.ref.ReferenceQueue;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.logging.Logger;

public class Seq {
    static final RefTracker tracker;
    private static Logger log = Logger.getLogger("GoSeq");
    private static final int NULL_REFNUM = 41;
    public static final Ref nullRef = new Ref(NULL_REFNUM, null);
    private static final GoRefQueue goRefQueue = new GoRefQueue();

    public interface GoObject {
        int incRefnum();
    }

    public static class GoRef extends PhantomReference<GoObject> {
        final int refnum;

        public GoRef(int refnum, GoObject obj, GoRefQueue queue) {
            super(obj, queue);
            if (refnum > 0) {
                throw new RuntimeException("GoRef instantiated with a Java refnum " + refnum);
            }
            this.refnum = refnum;
        }
    }

    public static class GoRefQueue extends ReferenceQueue<GoObject> {
        private final Collection<GoRef> refs = Collections.synchronizedCollection(new HashSet<GoRef>());

        public GoRefQueue() {
            Thread thread = new Thread(new Runnable() {
                @Override
                public void run() {
                    while (true) {
                        try {
                            GoRef ref = (GoRef) GoRefQueue.this.remove();
                            GoRefQueue.this.refs.remove(ref);
                            Seq.destroyRef(ref.refnum);
                            ref.clear();
                        } catch (InterruptedException ignored) {
                        }
                    }
                }
            });
            thread.setDaemon(true);
            thread.setName("GoRefQueue Finalizer Thread");
            thread.start();
        }

        public void track(int refnum, GoObject obj) {
            this.refs.add(new GoRef(refnum, obj, this));
        }
    }

    public interface Proxy extends GoObject {
    }

    public static final class Ref {
        public final Object obj;
        private int refcnt;
        public final int refnum;

        public Ref(int refnum, Object obj) {
            if (refnum < 0) {
                throw new RuntimeException("Ref instantiated with a Go refnum " + refnum);
            }
            this.refnum = refnum;
            this.refcnt = 0;
            this.obj = obj;
        }

        public void inc() {
            if (this.refcnt == Integer.MAX_VALUE) {
                throw new RuntimeException("refnum " + this.refnum + " overflow");
            }
            this.refcnt++;
        }
    }

    public static final class RefMap {
        private int next = 0;
        private int live = 0;
        private int[] keys = new int[16];
        private Ref[] objs = new Ref[16];

        private void grow() {
            Ref[] newObjs;
            int newLen = roundPow2(this.live) * 2;
            int[] newKeys = this.keys;
            if (newLen > newKeys.length) {
                newKeys = new int[newKeys.length * 2];
                newObjs = new Ref[this.objs.length * 2];
            } else {
                newObjs = this.objs;
            }
            int j = 0;
            for (int i = 0; i < this.keys.length; i++) {
                Ref obj = this.objs[i];
                if (obj != null) {
                    newKeys[j] = this.keys[i];
                    newObjs[j] = obj;
                    j++;
                }
            }
            for (int i = j; i < newKeys.length; i++) {
                newKeys[i] = 0;
                newObjs[i] = null;
            }
            this.keys = newKeys;
            this.objs = newObjs;
            this.next = j;
            if (this.live != j) {
                throw new RuntimeException("bad state: live=" + this.live + ", next=" + this.next);
            }
        }

        private static int roundPow2(int x) {
            int p = 1;
            while (p < x) {
                p *= 2;
            }
            return p;
        }

        public Ref get(int key) {
            int i = Arrays.binarySearch(this.keys, 0, this.next, key);
            if (i >= 0) {
                return this.objs[i];
            }
            return null;
        }

        public void put(int key, Ref obj) {
            if (obj == null) {
                throw new RuntimeException("put a null ref (with key " + key + ")");
            }
            int i = Arrays.binarySearch(this.keys, 0, this.next, key);
            if (i >= 0) {
                if (this.objs[i] == null) {
                    this.objs[i] = obj;
                    this.live++;
                }
                if (this.objs[i] != obj) {
                    throw new RuntimeException("replacing an existing ref (with key " + key + ")");
                }
                return;
            }
            if (this.next >= this.keys.length) {
                grow();
                i = Arrays.binarySearch(this.keys, 0, this.next, key);
            }
            int insertIdx = ~i;
            if (insertIdx < this.next) {
                System.arraycopy(this.keys, insertIdx, this.keys, insertIdx + 1, this.next - insertIdx);
                System.arraycopy(this.objs, insertIdx, this.objs, insertIdx + 1, this.next - insertIdx);
            }
            this.keys[insertIdx] = key;
            this.objs[insertIdx] = obj;
            this.live++;
            this.next++;
        }

        public void remove(int key) {
            int i = Arrays.binarySearch(this.keys, 0, this.next, key);
            if (i >= 0 && this.objs[i] != null) {
                this.objs[i] = null;
                this.live--;
            }
        }
    }

    public static final class RefTracker {
        private static final int REF_OFFSET = 42;
        private int next = REF_OFFSET;
        private final RefMap javaObjs = new RefMap();
        private final IdentityHashMap<Object, Integer> javaRefs = new IdentityHashMap<>();

        public synchronized void dec(int refnum) {
            if (refnum <= 0) {
                Seq.log.severe("dec request for Go object " + refnum);
                return;
            }
            if (refnum == Seq.nullRef.refnum) {
                return;
            }
            Ref obj = this.javaObjs.get(refnum);
            if (obj == null) {
                throw new RuntimeException("referenced Java object is not found: refnum=" + refnum);
            }
            obj.refcnt--;
            if (obj.refcnt <= 0) {
                this.javaObjs.remove(refnum);
                this.javaRefs.remove(obj.obj);
            }
        }

        public synchronized Ref get(int refnum) {
            if (refnum < 0) {
                throw new RuntimeException("ref called with Go refnum " + refnum);
            }
            if (refnum == Seq.NULL_REFNUM) {
                return Seq.nullRef;
            }
            Ref obj = this.javaObjs.get(refnum);
            if (obj != null) {
                return obj;
            }
            throw new RuntimeException("unknown java Ref: " + refnum);
        }

        public synchronized int inc(Object o) {
            if (o == null) {
                return Seq.NULL_REFNUM;
            }
            if (o instanceof Proxy) {
                return ((Proxy) o).incRefnum();
            }
            Integer refnum = this.javaRefs.get(o);
            if (refnum == null) {
                if (this.next == Integer.MAX_VALUE) {
                    throw new RuntimeException("createRef overflow for " + o);
                }
                refnum = this.next++;
                this.javaRefs.put(o, refnum);
            }
            int num = refnum;
            Ref obj = this.javaObjs.get(num);
            if (obj == null) {
                obj = new Ref(num, o);
                this.javaObjs.put(num, obj);
            }
            obj.inc();
            return num;
        }

        public synchronized void incRefnum(int refnum) {
            Ref obj = this.javaObjs.get(refnum);
            if (obj == null) {
                throw new RuntimeException("referenced Java object is not found: refnum=" + refnum);
            }
            obj.inc();
        }
    }

    static {
        System.loadLibrary("gojni");
        init();
        Universe.touch();
        tracker = new RefTracker();
    }

    private Seq() {
    }

    public static void decRef(int refnum) {
        tracker.dec(refnum);
    }

    public static native void destroyRef(int refnum);

    public static Ref getRef(int refnum) {
        return tracker.get(refnum);
    }

    public static int incGoObjectRef(GoObject o) {
        return o.incRefnum();
    }

    public static native void incGoRef(int refnum, GoObject o);

    public static int incRef(Object o) {
        return tracker.inc(o);
    }

    public static void incRefnum(int refnum) {
        tracker.incRefnum(refnum);
    }

    private static native void init();

    public static void setContext(Context ctx) {
        setContext((Object) ctx);
    }

    public static native void setContext(Object ctx);

    public static void touch() {
    }

    public static void trackGoRef(int refnum, GoObject obj) {
        if (refnum > 0) {
            throw new RuntimeException("trackGoRef called with Java refnum " + refnum);
        }
        goRefQueue.track(refnum, obj);
    }
}
