package io.jjamtong.sandbox.common;

import io.jjamtong.evidence.ArtifactDigests;
import io.jjamtong.evidence.BuildIdentity;
import io.jjamtong.evidence.EvidenceLinker;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;

/** Reads an external final-artifact sidecar; this is metadata, not runtime tracing. */
public final class BuildEvidence {
    private final Optional<BuildIdentity> identity;
    private final String sourceState;
    public BuildEvidence(Path manifest, Path artifact) throws IOException {
        if (!Files.exists(manifest)) {
            identity = Optional.empty();
            sourceState = "unknown";
            return;
        }
        Properties p = new Properties();
        try (InputStream in = Files.newInputStream(manifest)) {
            p.load(in);
        }
        BuildIdentity b = new BuildIdentity(p.getProperty("repository"),
            p.getProperty("revision"),
            p.getProperty("build"),
            p.getProperty("module"),
            p.getProperty("artifactSha256"));
        if (!ArtifactDigests.sha256(artifact).equals(b.artifactSha256())) {
            throw new IOException("Artifact digest differs from supplied build sidecar");
        }
        identity = Optional.of(b);
        sourceState = p.getProperty("sourceState", "unknown");
    }

    public static BuildEvidence fromEnvironment() throws IOException {
        return new BuildEvidence(Path.of(System.getenv().getOrDefault("JJAM_BUILD_MANIFEST", "/app/evidence.properties")),
            Path.of(System.getenv().getOrDefault("JJAM_ARTIFACT_PATH", "/app/app.jar")));
    }

    public Optional<BuildIdentity> identity() {
        return identity;
    }

    public String build() {
        return identity.map(BuildIdentity::build).orElse("unknown");
    }

    public Map<String, Object> view() {
        var result = new LinkedHashMap<String, Object>();
        result.put("build", identity.orElse(null));
        result.put("sourceState", sourceState);
        result.put("artifactDigestVerified", identity.isPresent());
        result.put("analysisLinkStatus", EvidenceLinker.compare(Optional.empty(), identity).status().name());
        result.put("automaticMethodAnalysis", false);
        result.put("runtimeMethodTracing", false);
        return result;
    }
}
