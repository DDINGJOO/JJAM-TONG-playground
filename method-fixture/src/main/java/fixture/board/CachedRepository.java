package fixture.board;

/** A deterministic alternate implementation; it does not access Redis. */
public final class CachedRepository implements Repository {
    @Override public String find(String key) { return "CACHE_SINGLE"; }
    @Override public String find(String key, int limit) { return "CACHE_LIMITED"; }
}
