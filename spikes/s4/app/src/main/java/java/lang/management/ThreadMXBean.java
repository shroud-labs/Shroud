package java.lang.management;

/** S4 spike stub, see ManagementFactory. */
public interface ThreadMXBean {
    void setThreadCpuTimeEnabled(boolean enable);
    long getCurrentThreadCpuTime();
    long getCurrentThreadUserTime();
    long[] getAllThreadIds();
    ThreadInfo[] getThreadInfo(long[] ids, int maxDepth);
    ThreadInfo[] dumpAllThreads(boolean lockedMonitors, boolean lockedSynchronizers);
}
