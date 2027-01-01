"""Durable game snapshots and native BedWars statistics, queried off the event loop."""
import json
import re
import sqlite3
import uuid
from pathlib import Path

import pymysql
import yaml

from .group_mysql import mysql_settings


def bedwars_rows(root, player_uuid=None):
    directory = Path(root) / "server/bw/plugins/BedWars1058"
    config = directory / "config.yml"
    if not config.exists():
        return []
    options = (yaml.safe_load(config.read_text(encoding="utf-8")) or {}).get("database", {})
    sql = "SELECT uuid,name,first_play,last_play,wins,kills,final_kills,looses,deaths,final_deaths,beds_destroyed,games_played FROM global_stats"
    if options.get("enable"):
        connection = pymysql.connect(host=options["host"], port=int(options.get("port", 3306)),
                                     user=options["user"], password=options["pass"], database=options["database"],
                                     charset="utf8mb4", connect_timeout=4, read_timeout=8,
                                     ssl={"check_hostname": False} if options.get("ssl") else None)
        placeholder = "%s"
    else:
        path = directory / "Cache/shop.db"
        if not path.exists():
            return []
        connection = sqlite3.connect(path.resolve().as_uri() + "?mode=ro", uri=True, timeout=2)
        placeholder = "?"
    try:
        cursor = connection.cursor()
        cursor.execute(sql + (" WHERE uuid=" + placeholder if player_uuid else ""),
                       (str(uuid.UUID(player_uuid)),) if player_uuid else ())
        names = [column[0] for column in cursor.description]
        result = []
        for values in cursor.fetchall():
            row = dict(zip(names, values))
            try:
                row["uuid"] = str(uuid.UUID(row["uuid"]))
            except (ValueError, TypeError, AttributeError):
                continue
            row["losses"] = row.pop("looses")
            for field in ("first_play", "last_play"):
                row[field] = str(row[field]) if row[field] is not None else None
            row["source"] = "native_database"
            row["available"] = True
            result.append(row)
        return result
    finally:
        connection.close()


class History:
    def __init__(self, storage, table="mcqq_game_statistics_snapshots"):
        if not re.fullmatch(r"[A-Za-z_][A-Za-z0-9_]{0,63}", table):
            raise ValueError("statistics table")
        self.options = mysql_settings(storage)
        self.table = table

    def initialize(self):
        with pymysql.connect(**self.options) as db, db.cursor() as cursor:
            try:
                cursor.execute(f"SELECT server,player_uuid,captured_ms,payload FROM {self.table} LIMIT 0")
                return
            except (pymysql.err.ProgrammingError, pymysql.err.OperationalError) as failure:
                if failure.args[0] != 1146:
                    raise
            cursor.execute(f"""CREATE TABLE IF NOT EXISTS {self.table} (
                server VARCHAR(16) NOT NULL, player_uuid CHAR(36) NOT NULL,
                captured_ms BIGINT NOT NULL, payload MEDIUMTEXT NOT NULL,
                PRIMARY KEY(server,player_uuid,captured_ms),
                INDEX player_time(player_uuid,captured_ms)
            ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4""")
            db.commit()

    def save(self, snapshots):
        rows = [(item["server"], str(uuid.UUID(item["uuid"])), int(item["updated_at"]),
                 json.dumps(item, ensure_ascii=False, separators=(",", ":"))) for item in snapshots]
        if not rows:
            return
        with pymysql.connect(**self.options) as db, db.cursor() as cursor:
            cursor.executemany(f"INSERT IGNORE INTO {self.table}(server,player_uuid,captured_ms,payload) VALUES (%s,%s,%s,%s)", rows)
            db.commit()

    def read(self, player_uuid, start, end, limit=200):
        player_uuid = str(uuid.UUID(player_uuid))
        if start < 0 or end < start or not 1 <= limit <= 1000:
            raise ValueError("statistics interval")
        with pymysql.connect(**self.options) as db, db.cursor() as cursor:
            cursor.execute(f"SELECT payload FROM {self.table} WHERE player_uuid=%s AND captured_ms>=%s AND captured_ms<=%s ORDER BY captured_ms,server LIMIT %s",
                           (player_uuid, start, end, limit + 1))
            rows = cursor.fetchall()
        return {"uuid": player_uuid, "start": start, "end": end,
                "snapshots": [json.loads(row[0]) for row in rows[:limit]], "truncated": len(rows) > limit,
                "sampling_interval_ms": 60000}
