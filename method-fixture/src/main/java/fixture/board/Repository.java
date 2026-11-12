package fixture.board;

public interface Repository {
    String find(String key);
    String find(String key, int limit);
}
