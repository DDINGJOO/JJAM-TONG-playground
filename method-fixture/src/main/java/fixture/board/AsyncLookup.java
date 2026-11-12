package fixture.board;

/** Named runnable keeps the async target and descriptor stable across compilers. */
public final class AsyncLookup implements Runnable {
    private final Repository repository;
    private final String key;
    private volatile String result;

    public AsyncLookup(Repository repository, String key) {
        this.repository = repository;
        this.key = key;
    }

    @Override public void run() { result = repository.find(key); }

    public String result() { return result; }
}
