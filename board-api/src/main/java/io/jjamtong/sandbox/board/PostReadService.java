package io.jjamtong.sandbox.board;

import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
final class PostReadService {
    record Read(Post post, String source) {
    }

    private final JdbcTemplate jdbc;
    private final CacheGateway cache;
    private final LocalFaults faults;
    PostReadService(JdbcTemplate jdbc, CacheGateway cache, LocalFaults faults) {
        this.jdbc = jdbc;
        this.cache = cache;
        this.faults = faults;
    }
    Read find(String id, boolean fresh) {
        boolean cacheUnavailable = false;
        if (!fresh) {
            try {
                Optional<Post> found = cache.find(id);
                if (found.isPresent()) {
                    return new Read(found.get(),"HIT");
                }
            }
            catch (RuntimeException ex) {
                cacheUnavailable = true;
            }
        }
        faults.beforeRead(jdbc);
        var rows = jdbc.query("SELECT id::text,title,content FROM posts WHERE id=?::uuid",
            (rs, n) -> new Post(rs.getString(1), rs.getString(2), rs.getString(3)),
            id);
        if (rows.isEmpty()) {
            throw new PostWriteService.PostMissing();
        }
        Post post = rows.getFirst();
        try {
            cache.put(post);
        }
        catch (RuntimeException ex) {
            cacheUnavailable = true;
        }
        return new Read(post, cacheUnavailable ? "FALLBACK" : fresh ? "BYPASS" : "MISS");
    }
    void invalidate(String id) {
        try {
            cache.invalidate(id);
        }
        catch (RuntimeException ignored) {
            /* TTL bounds stale data; this is not atomic with DB. */
        }
    }
}
