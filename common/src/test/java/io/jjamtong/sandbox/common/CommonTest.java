package io.jjamtong.sandbox.common;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class CommonTest {
    @TempDir
    Path temporary;
    @Test
    void eventRoundTripPreservesIdentityAndUnicode() {
        var e = new PostEvent("e-1", "p-1", "CREATED", "합성 글", "build-1", "2026-11-12T00:00:00Z");
        assertEquals(e, EventCodec.decode(EventCodec.encode(e)));
    }

    @Test
    void missingManifestCannotInventAnalysis() throws Exception {
        var view = new BuildEvidence(temporary.resolve("missing"), temporary.resolve("unused")).view();
        assertEquals("UNRESOLVED", view.get("analysisLinkStatus"));
        assertNull(view.get("build"));
    }

    @Test
    void tamperedArtifactIsRejected() throws Exception {
        Path artifact = temporary.resolve("app.jar"), manifest = temporary.resolve("evidence.properties");
        Files.writeString(artifact,"actual");
        Files.writeString(manifest,
            "repository=synthetic\nrevision=revision-1\nbuild=build-1\nmodule=api\nartifactSha256="+"0".repeat(64)+"\n");
        assertThrows(java.io.IOException.class, ()  ->  new BuildEvidence(manifest, artifact));
    }
}
