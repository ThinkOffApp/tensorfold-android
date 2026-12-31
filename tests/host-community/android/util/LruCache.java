package android.util;

/** For the tests on the computer, where Android's own classes are only names. It keeps nothing. */
public class LruCache<K, V> {
    public LruCache(int maxSize) {}

    protected int sizeOf(K key, V value) { return 1; }

    public final V get(K key) { return null; }

    public final V put(K key, V value) { return null; }
}
