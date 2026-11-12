package fixture.board;

/** A deterministic dispatch fixture; it does not access a real JDBC database. */
public final class JdbcRepository implements Repository {
    @Override public String find(String key) { return "JDBC_SINGLE"; }
    @Override public String find(String key, int limit) { return "JDBC_LIMITED"; }
}
