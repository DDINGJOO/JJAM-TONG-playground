package fixture.board;

/** A small validation boundary used to verify graph refresh across real commits. */
final class RefreshPolicy {
    private RefreshPolicy() { }

    static void validateInput(String key) {
        if (!hasKey(key)) {
            throw new IllegalArgumentException("A fixture key is required");
        }
    }

    private static boolean hasKey(String key) {
        return key != null && !key.isBlank();
    }
}
