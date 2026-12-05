"""Read-only artifact validation: never installs files or requires root."""

import hashlib
from pathlib import Path
import subprocess
import tempfile
import unittest


INSTALLER = Path(__file__).with_name("install.sh")


class ArtifactValidationTest(unittest.TestCase):
    def setUp(self):
        self.temporary = tempfile.TemporaryDirectory(prefix="teza-artifact-")
        self.addCleanup(self.temporary.cleanup)
        self.bundle = Path(self.temporary.name)
        jar = b"synthetic artifact for checksum validation"
        (self.bundle / "app.jar").write_bytes(jar)
        self.digest = hashlib.sha256(jar).hexdigest()
        (self.bundle / "app.jar.sha256").write_text(f"{self.digest}  app.jar\n")
        (self.bundle / "COMMIT").write_text("a" * 40 + "\n")

    def check(self):
        return subprocess.run(
            ["bash", str(INSTALLER), "--check", str(self.bundle)],
            capture_output=True, text=True, check=False,
        )

    def test_accepts_complete_matching_artifact_without_root(self):
        result = self.check()
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual(sorted(p.name for p in self.bundle.iterdir()),
                         ["COMMIT", "app.jar", "app.jar.sha256"])

    def test_rejects_modified_jar(self):
        (self.bundle / "app.jar").write_bytes(b"changed after checksum generation")
        self.assertNotEqual(self.check().returncode, 0)

    def test_rejects_manifest_pointing_outside_bundle(self):
        (self.bundle / "app.jar.sha256").write_text(f"{self.digest}  ../app.jar\n")
        result = self.check()
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("Invalid checksum manifest", result.stderr)

    def test_rejects_extra_manifest_entry(self):
        with (self.bundle / "app.jar.sha256").open("a") as manifest:
            manifest.write(f"{self.digest}  app.jar\n")
        self.assertNotEqual(self.check().returncode, 0)

    def test_rejects_missing_artifact_file(self):
        (self.bundle / "app.jar").unlink()
        self.assertNotEqual(self.check().returncode, 0)

    def test_rejects_missing_or_invalid_commit_identifier(self):
        for value in ["", "main\n", "a" * 40 + "\n" + "b" * 40 + "\n"]:
            with self.subTest(value=value):
                (self.bundle / "COMMIT").write_text(value)
                self.assertNotEqual(self.check().returncode, 0)


if __name__ == "__main__":
    unittest.main()
