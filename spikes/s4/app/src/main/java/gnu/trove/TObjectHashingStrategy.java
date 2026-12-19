package gnu.trove;

/**
 * S4 spike stub. IntelliJ's FileUtil probes for trove with Class.forName and falls back to null,
 * but ART still resolves the type on `checkcast null`, so the class must exist.
 */
public interface TObjectHashingStrategy<T> extends java.io.Serializable {
    int computeHashCode(T object);
    boolean equals(T o1, T o2);
}
