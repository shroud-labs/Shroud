package java.lang.management;

/** S4 spike stub, see ManagementFactory. Never instantiated. */
public abstract class ThreadInfo {
    public abstract String getThreadName();
    public abstract Thread.State getThreadState();
    public abstract StackTraceElement[] getStackTrace();
    public abstract String getLockName();
    public abstract long getLockOwnerId();
    public abstract String getLockOwnerName();
    public abstract boolean isInNative();
    public abstract boolean isSuspended();
}
