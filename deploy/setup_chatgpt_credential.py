"""Provision one user-scoped encrypted systemd credential without a password."""
import base64
import os
from pathlib import Path
import subprocess


def setup(path):
    path = Path(path)
    if path.is_symlink():
        raise ValueError("Credential path must not be a symlink")
    if path.exists():
        if not path.is_file() or path.stat().st_mode & 0o077:
            raise ValueError("Existing credential must be a private regular file")
        subprocess.run(["systemd-creds", "--user", "--name=mcqq-chatgpt-key", "decrypt", str(path), "/dev/null"],
                       check=True, stdin=subprocess.DEVNULL, stdout=subprocess.DEVNULL, timeout=20)
        return False
    key = base64.b64encode(os.urandom(32))
    encrypted = subprocess.run(["systemd-creds", "--user", "--with-key=host", "--name=mcqq-chatgpt-key",
                                "encrypt", "-", "-"], input=key, capture_output=True, check=True, timeout=20).stdout
    recovered = subprocess.run(["systemd-creds", "--user", "--name=mcqq-chatgpt-key", "decrypt", "-", "-"],
                                input=encrypted, capture_output=True, check=True, timeout=20).stdout
    if recovered != key:
        raise ValueError("Encrypted service credential verification failed")
    path.parent.mkdir(mode=0o700, parents=True, exist_ok=True)
    descriptor = os.open(path, os.O_WRONLY | os.O_CREAT | os.O_EXCL, 0o600)
    with os.fdopen(descriptor, "wb") as stream:
        stream.write(encrypted)
        stream.flush()
        os.fsync(stream.fileno())
    return True


if __name__ == "__main__":
    import argparse
    parser = argparse.ArgumentParser()
    parser.add_argument("path")
    args = parser.parse_args()
    print("Encrypted service credential created" if setup(args.path) else "Existing encrypted service credential retained")
