"""Negative controls for published JAR/sidecar evidence; no Docker required."""
import hashlib
from pathlib import Path
import tempfile
import unittest
import zipfile

from verify import verify_artifact


class BuildEvidenceTests(unittest.TestCase):
    def setUp(self):
        self.temporary = tempfile.TemporaryDirectory()
        self.addCleanup(self.temporary.cleanup)
        self.directory = Path(self.temporary.name)
        self.identity = {"repository": "synthetic", "revision": "test-commit", "build": "test-build",
                         "module": "board-api", "sourceState": "clean"}
        self.write_jar("JJAM-Build-Id: test-build\r\n")

    def write_jar(self, build_header):
        jar = self.directory / "board-api.jar"
        with zipfile.ZipFile(jar, "w") as archive:
            archive.writestr("META-INF/MANIFEST.MF", "Manifest-Version: 1.0\r\n" + build_header + "\r\n")
        self.identity["artifactSha256"] = hashlib.sha256(jar.read_bytes()).hexdigest()
        self.write_sidecar()

    def write_sidecar(self):
        (self.directory / "board-api.properties").write_text(
            "".join(f"{key}={value}\n" for key, value in self.identity.items()))

    def test_matching_archive_and_sidecar(self):
        verify_artifact(self.directory, self.identity)

    def test_same_hash_and_sidecar_cannot_hide_wrong_embedded_build(self):
        self.write_jar("JJAM-Build-Id: stale-build\r\n")
        with self.assertRaisesRegex(AssertionError, "Embedded manifest"):
            verify_artifact(self.directory, self.identity)

    def test_altered_artifact_bytes_rejected(self):
        with (self.directory / "board-api.jar").open("ab") as stream:
            stream.write(b"changed")
        with self.assertRaisesRegex(AssertionError, "Artifact hash"):
            verify_artifact(self.directory, self.identity)

    def test_sidecar_revision_drift_rejected(self):
        expected = dict(self.identity)
        self.identity["revision"] = "another-commit"
        self.write_sidecar()
        with self.assertRaisesRegex(AssertionError, "Sidecar differs: revision"):
            verify_artifact(self.directory, expected)

    def test_folded_manifest_header_is_read(self):
        self.write_jar("JJAM-Build-Id: test-\r\n build\r\n")
        verify_artifact(self.directory, self.identity)


if __name__ == "__main__":
    unittest.main()
