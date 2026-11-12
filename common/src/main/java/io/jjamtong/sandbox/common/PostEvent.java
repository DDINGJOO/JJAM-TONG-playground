package io.jjamtong.sandbox.common;

public record PostEvent(String eventId, String postId, String action, String title, String originBuild, String occurredAt) {
}
