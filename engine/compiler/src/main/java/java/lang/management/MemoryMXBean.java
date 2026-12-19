package java.lang.management;

import javax.management.NotificationEmitter;
import javax.management.NotificationFilter;
import javax.management.NotificationListener;

/** S4 spike stub, see ManagementFactory. Low-memory notifications never fire. */
public class MemoryMXBean implements NotificationEmitter {
    public void addNotificationListener(NotificationListener l, NotificationFilter f, Object handback) {}
}
