package io.jjamtong.sandbox.board;

import java.util.Optional;

interface CacheGateway {
    Optional<Post> find(String id);
    void put(Post post);
    void invalidate(String id);
}
