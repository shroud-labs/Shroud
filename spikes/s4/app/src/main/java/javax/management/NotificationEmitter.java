package javax.management;

/** S4 spike stub, see java.lang.management.ManagementFactory. */
public interface NotificationEmitter {
    void addNotificationListener(NotificationListener listener, NotificationFilter filter, Object handback);
}
