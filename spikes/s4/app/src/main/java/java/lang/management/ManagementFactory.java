package java.lang.management;

import java.util.Collections;
import java.util.List;

/**
 * S4 spike stub. ART has no java.lang.management; the Kotlin compiler only uses it for timing
 * and low-memory statistics. Values are approximations or empty.
 */
public final class ManagementFactory {
    private ManagementFactory() {}

    private static final ThreadMXBean THREADS = new ThreadMXBean() {
        public void setThreadCpuTimeEnabled(boolean enable) {}
        public long getCurrentThreadCpuTime() { return android.os.Debug.threadCpuTimeNanos(); }
        public long getCurrentThreadUserTime() { return android.os.Debug.threadCpuTimeNanos(); }
        public long[] getAllThreadIds() { return new long[0]; }
        public ThreadInfo[] getThreadInfo(long[] ids, int maxDepth) { return new ThreadInfo[0]; }
        public ThreadInfo[] dumpAllThreads(boolean lockedMonitors, boolean lockedSynchronizers) { return new ThreadInfo[0]; }
    };

    private static final MemoryMXBean MEMORY = new MemoryMXBean();

    public static ThreadMXBean getThreadMXBean() { return THREADS; }
    public static CompilationMXBean getCompilationMXBean() { return () -> 0L; }
    public static RuntimeMXBean getRuntimeMXBean() { return Collections::emptyList; }
    public static MemoryMXBean getMemoryMXBean() { return MEMORY; }
    public static List<GarbageCollectorMXBean> getGarbageCollectorMXBeans() { return Collections.emptyList(); }
    public static List<MemoryPoolMXBean> getMemoryPoolMXBeans() { return Collections.emptyList(); }
}
