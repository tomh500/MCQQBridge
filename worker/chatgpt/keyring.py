"""Read the service credential or an explicitly unlocked Secret Service key."""
import base64
import os
from pathlib import Path
import stat
import sys


def service_key(directory):
    path = Path(directory) / "mcqq-chatgpt-key"
    metadata = path.lstat()
    if not stat.S_ISREG(metadata.st_mode):
        raise ValueError("invalid_service_credential")
    if os.name == "posix" and (metadata.st_uid != os.getuid() or metadata.st_mode & 0o077):
        raise ValueError("invalid_service_credential_permissions")
    value = path.read_bytes().strip()
    if len(base64.b64decode(value, validate=True)) != 32:
        raise ValueError("invalid_service_credential")
    return value.decode("ascii")


def main():
    action = sys.argv[1]
    if action not in ("available", "create", "read"):
        raise ValueError("invalid_action")
    if directory := os.environ.get("CREDENTIALS_DIRECTORY"):
        value = service_key(directory)
        print("available" if action == "available" else value, end="")
        return
    import gi
    gi.require_version("Secret", "1")
    from gi.repository import Secret
    service = Secret.Service.get_sync(Secret.ServiceFlags.OPEN_SESSION | Secret.ServiceFlags.LOAD_COLLECTIONS, None)
    collection = Secret.Collection.for_alias_sync(service, Secret.COLLECTION_DEFAULT, Secret.CollectionFlags.NONE, None)
    if collection is None or collection.get_locked():
        raise RuntimeError("storage_encryption_unavailable")
    if action == "available":
        print("available")
        return
    schema = Secret.Schema.new("top.luotiany1.mcqqbridge.chatgpt", Secret.SchemaFlags.NONE,
                               {"application": Secret.SchemaAttributeType.STRING})
    attributes = {"application": "top.luotiany1.mcqqbridge.chatgpt"}
    value = Secret.password_lookup_sync(schema, attributes, None)
    if value is None and action == "create":
        value = base64.b64encode(os.urandom(32)).decode()
        if not Secret.password_store_sync(schema, attributes, Secret.COLLECTION_DEFAULT,
                                          "MCQQBridge ChatGPT credential encryption", value, None):
            raise RuntimeError("storage_encryption_unavailable")
    if value is None or len(base64.b64decode(value, validate=True)) != 32:
        raise RuntimeError("storage_encryption_unavailable")
    # Only the private child pipe receives this key; it never enters arguments or logs.
    sys.stdout.write(value)


if __name__ == "__main__":
    try:
        main()
    except Exception:
        raise SystemExit(1) from None
