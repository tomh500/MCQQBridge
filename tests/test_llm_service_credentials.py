import base64
import importlib.util
import os
from pathlib import Path
import tempfile
import unittest


spec = importlib.util.spec_from_file_location("mcqq_credential_helper",
    Path(__file__).resolve().parents[1] / "worker/chatgpt/keyring.py")
helper = importlib.util.module_from_spec(spec)
spec.loader.exec_module(helper)


class ServiceCredentialTests(unittest.TestCase):
    def setUp(self):
        self.folder = tempfile.TemporaryDirectory()
        self.addCleanup(self.folder.cleanup)
        self.root = Path(self.folder.name)
        self.path = self.root / "mcqq-chatgpt-key"

    def test_service_supplied_key_is_reused_without_a_password(self):
        value = base64.b64encode(bytes(range(32)))
        self.path.write_bytes(value)
        self.path.chmod(0o600)
        self.assertEqual(helper.service_key(self.root), value.decode())
        self.assertEqual(helper.service_key(self.root), value.decode())

    def test_missing_or_invalid_key_does_not_create_a_fallback(self):
        with self.assertRaises(FileNotFoundError):
            helper.service_key(self.root)
        self.assertFalse(self.path.exists())
        for value in (b"invalid-base64!", base64.b64encode(b"short")):
            self.path.write_bytes(value)
            self.path.chmod(0o600)
            with self.assertRaises(ValueError):
                helper.service_key(self.root)

    @unittest.skipUnless(os.name == "posix", "POSIX credential permissions")
    def test_readable_by_other_users_is_rejected(self):
        self.path.write_bytes(base64.b64encode(bytes(32)))
        self.path.chmod(0o644)
        with self.assertRaisesRegex(ValueError, "permissions"):
            helper.service_key(self.root)

    @unittest.skipUnless(os.name == "posix", "POSIX symlink support")
    def test_symlink_is_rejected(self):
        actual = self.root / "actual"
        actual.write_bytes(base64.b64encode(bytes(32)))
        actual.chmod(0o600)
        self.path.symlink_to(actual)
        with self.assertRaises(ValueError):
            helper.service_key(self.root)
