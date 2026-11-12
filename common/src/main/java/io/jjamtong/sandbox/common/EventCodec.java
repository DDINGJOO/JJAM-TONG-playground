package io.jjamtong.sandbox.common;

import tools.jackson.databind.json.JsonMapper;

public final class EventCodec {
    private static final JsonMapper MAPPER = JsonMapper.builder().build();
    private EventCodec() {
    }

    public static String encode(PostEvent event) {
        return MAPPER.writeValueAsString(event);
    }

    public static PostEvent decode(String json) {
        return MAPPER.readValue(json, PostEvent.class);
    }
}
