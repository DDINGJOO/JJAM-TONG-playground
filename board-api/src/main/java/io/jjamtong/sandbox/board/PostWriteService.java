package io.jjamtong.sandbox.board;

import io.jjamtong.sandbox.common.*;
import java.time.Instant;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class PostWriteService {
    private final JdbcTemplate jdbc;
    private final LocalFaults faults;
    private final BuildEvidence evidence;
    PostWriteService(JdbcTemplate jdbc, LocalFaults faults, BuildEvidence evidence) {
        this.jdbc = jdbc;
        this.faults = faults;
        this.evidence = evidence;
    }

    @Transactional
    public Post create(String title, String content) {
        Post p = new Post(UUID.randomUUID().toString(), normalizeTitle(title), validate(content,"content", 4000));
        jdbc.update("INSERT INTO posts(id,title,content) VALUES (?::uuid,?,?)", p.id(), p.title(), p.content());
        appendEvent(p, "CREATED");
        faults.afterPostWrite(jdbc);
        return p;
    }

    @Transactional
    public Post update(String id, String title, String content) {
        Post p = new Post(id, normalizeTitle(title), validate(content,"content", 4000));
        if (jdbc.update("UPDATE posts SET title=?,content=? WHERE id=?::uuid", p.title(), p.content(), id) != 1) {
            throw new PostMissing();
        }
        appendEvent(p,"UPDATED");
        return p;
    }

    @Transactional
    public void delete(String id) {
        if (jdbc.update("DELETE FROM posts WHERE id=?::uuid", id) != 1) {
            throw new PostMissing();
        }
        appendEvent(new Post(id,"deleted",""),"DELETED");
    }

    private void appendEvent(Post p, String action) {
        var event = new PostEvent(UUID.randomUUID().toString(), p.id(), action, p.title(), evidence.build(), Instant.now().toString());
        jdbc.update("INSERT INTO outbox(event_id,post_id,payload) VALUES (?::uuid,?::uuid,?)",
            event.eventId(),
            p.id(),
            EventCodec.encode(event));
    }

    private String normalizeTitle(String title) {
        return validate(title,"title").strip();
    }

    private String validate(String text, String field) {
        return validate(text, field, 200);
    }

    private String validate(String text, String field, int max) {
        if (text == null  ||  text.isBlank()  ||  text.length()>max) {
            throw new IllegalArgumentException(field+" must be nonblank and at most "+max+" characters");
        }
        return text.strip();
    }

    static final class PostMissing extends RuntimeException {
    }
}
