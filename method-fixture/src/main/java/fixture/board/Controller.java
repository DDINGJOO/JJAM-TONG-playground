package fixture.board;

public final class Controller {
    private final String reflectionClass;
    private final String reflectionMethod;

    public Controller(String reflectionClass, String reflectionMethod) {
        this.reflectionClass = reflectionClass;
        this.reflectionMethod = reflectionMethod;
    }

    public String scenario(String scenario) throws Exception {
        var service = new Service("cache".equals(scenario) ? new CachedRepository() : new JdbcRepository());
        return switch (scenario) {
            case "normal", "jdbc" -> service.list("normal");
            case "denied" -> service.list("denied");
            case "overload" -> service.lookup("normal", 2);
            case "cache" -> service.list("normal");
            case "reflection" -> service.reflective(reflectionClass, reflectionMethod, "normal");
            case "async" -> service.async("normal");
            case "recursive" -> "RECURSIVE_" + service.recursive(3);
            case "error" -> service.fail("normal");
            case "excluded" -> service.excluded("normal");
            default -> throw new IllegalArgumentException("Unknown scenario");
        };
    }
}
