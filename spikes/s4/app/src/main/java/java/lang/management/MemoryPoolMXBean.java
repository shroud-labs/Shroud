package java.lang.management;

/** S4 spike stub, see ManagementFactory. */
public interface MemoryPoolMXBean {
    MemoryType getType();
    MemoryUsage getUsage();
    boolean isUsageThresholdSupported();
    boolean isCollectionUsageThresholdSupported();
    void setUsageThreshold(long threshold);
    void setCollectionUsageThreshold(long threshold);
}
