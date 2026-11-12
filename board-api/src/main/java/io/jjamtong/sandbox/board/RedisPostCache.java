package io.jjamtong.sandbox.board;

import java.time.Duration;
import java.util.Optional;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

@Component
final class RedisPostCache implements CacheGateway {
    private final StringRedisTemplate redis;
    private final JsonMapper mapper = JsonMapper.builder().build();
    RedisPostCache(StringRedisTemplate redis) {
        this.redis = redis;
    }

    @Override
    public Optional<Post> find(String id) {
        String json = redis.opsForValue().get("post:"+id);
        return json == null ? Optional.empty() : Optional.of(mapper.readValue(json, Post.class));
    }

    @Override
    public void put(Post post) {
        redis.opsForValue().set("post:"+post.id(), mapper.writeValueAsString(post), Duration.ofSeconds(30));
    }

    @Override
    public void invalidate(String id) {
        redis.delete("post:"+id);
    }
}
