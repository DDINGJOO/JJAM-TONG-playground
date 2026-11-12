package fixture.external;

/** Deliberately outside the fixture.board instrumentation include scope. */
public final class ExcludedGateway {
    private ExcludedGateway() { }
    public static String lookup(String key) { return "EXCLUDED_AND_NATIVE_BOUNDARY"; }
}
