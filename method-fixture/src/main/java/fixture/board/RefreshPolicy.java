package fixture.board;

/** A small validation boundary used to verify graph refresh across real commits. */
final class RefreshPolicy {
    private RefreshPolicy() { }

    static void validate(String key) {
        legacyCheck(key);
    }

    private static void legacyCheck(String key) {
        if (key == null || key.isBlank()) {
            throw new IllegalArgumentException("A fixture key is required");
        }
    }
}
