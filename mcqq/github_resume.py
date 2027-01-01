"""Advance the GitHub event cutoff while notifications are disabled."""
import argparse
from contextlib import closing
from pathlib import Path
import sqlite3
import time


def advance(path, backup):
    with closing(sqlite3.connect(path.resolve().as_uri() + "?mode=rw", uri=True)) as db:
        with db:
            db.execute("BEGIN IMMEDIATE")
            if db.execute("SELECT 1 FROM deliveries LIMIT 1").fetchone():
                raise ValueError("Pending deliveries exist. Resolve the queue before resuming.")
            backup.touch(mode=0o600, exist_ok=False)
            with closing(sqlite3.connect(backup)) as copy, closing(
                sqlite3.connect(path.resolve().as_uri() + "?mode=ro", uri=True)
            ) as source:
                source.backup(copy)
                if copy.execute("PRAGMA integrity_check").fetchone() != ("ok",):
                    raise ValueError("Backup integrity check failed")
            return db.execute("UPDATE repositories SET initialized_at=?", (time.time(),)).rowcount


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("database", type=Path)
    parser.add_argument("backup", type=Path)
    args = parser.parse_args()
    print("Repositories updated:", advance(args.database, args.backup))
