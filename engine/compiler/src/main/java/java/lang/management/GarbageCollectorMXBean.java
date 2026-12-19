package java.lang.management;

/** S4 spike stub, see ManagementFactory. */
public interface GarbageCollectorMXBean {
    String getName();
    long getCollectionCount();
    long getCollectionTime();
}
