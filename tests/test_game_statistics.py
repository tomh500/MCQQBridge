import json
from pathlib import Path
import tempfile
import time
import unittest
import sqlite3
from contextlib import closing
from unittest.mock import patch

from mcqq.game_statistics import read_player, collect_snapshots
from mcqq.game_statistics_history import History, bedwars_rows


class GameStatisticsTests(unittest.TestCase):
    def test_native_mysql_ssl_flag_enables_driver_tls(self):
        with tempfile.TemporaryDirectory() as root:
            directory = Path(root) / "server/bw/plugins/BedWars1058"
            directory.mkdir(parents=True)
            (directory / "config.yml").write_text(
                "database:\n  enable: true\n  host: localhost\n  user: test\n  pass: unused\n  database: disposable\n  ssl: true\n", encoding="utf-8")
            with patch("mcqq.game_statistics_history.pymysql.connect") as connect:
                cursor = connect.return_value.cursor.return_value
                cursor.description = [("uuid",)]
                cursor.fetchall.return_value = []
                self.assertEqual(bedwars_rows(root), [])
                self.assertTrue(connect.call_args.kwargs["ssl"])
                connect.return_value.close.assert_called_once()

    def test_preprovisioned_history_does_not_require_create_privilege(self):
        with patch("mcqq.game_statistics_history.pymysql.connect") as connect:
            cursor = connect.return_value.__enter__.return_value.cursor.return_value.__enter__.return_value
            history = History({"mysql": {"host": "unused", "database": "disposable"}})
            history.initialize()
            self.assertEqual(cursor.execute.call_count, 1)
            self.assertTrue(cursor.execute.call_args.args[0].startswith("SELECT "))

    def test_outbox_acknowledged_only_after_mysql_commit(self):
        player = "9d0575df-b2bd-4a44-8b0e-cec98f42c144"
        with tempfile.TemporaryDirectory() as root:
            outbox = Path(root) / "server/survival/plugins/GALStatus/statistics-outbox"
            outbox.mkdir(parents=True)
            path = outbox / (player+"-1000.json")
            item = dict(schema_version=2, uuid=player, updated_at=1000, tracked_online_ms=500)
            path.write_text(json.dumps(item), encoding="utf-8")
            with patch("mcqq.game_statistics.bedwars_rows", return_value=[]), patch("mcqq.game_statistics.History") as fake:
                history = fake.return_value
                history.save.side_effect = OSError("database unavailable")
                with self.assertRaises(OSError):
                    collect_snapshots(root, history, {}, None)
                self.assertTrue(path.exists())
                history.save.side_effect = None
                collect_snapshots(root, history, {}, None)
                self.assertFalse(path.exists())
                saved = history.save.call_args.args[0]
                self.assertEqual(saved[0]["tracked_online_ms"], 500)
                self.assertEqual(saved[0]["server"], "survival")

    def test_native_bw_history_without_vanilla_snapshot(self):
        player = "9d0575df-b2bd-4a44-8b0e-cec98f42c144"
        with tempfile.TemporaryDirectory() as root:
            directory = Path(root) / "server/bw/plugins/BedWars1058"
            (directory / "Cache").mkdir(parents=True)
            (directory / "config.yml").write_text("database:\n  enable: false\n", encoding="utf-8")
            with closing(sqlite3.connect(directory / "Cache/shop.db")) as db:
                db.execute("CREATE TABLE global_stats(uuid,name,first_play,last_play,wins,kills,final_kills,looses,deaths,final_deaths,beds_destroyed,games_played)")
                db.execute("INSERT INTO global_stats VALUES (?,?,?,?,?,?,?,?,?,?,?,?)",
                           (player, "player", None, None, 12, 30, 20, 4, 10, 2, 15, 16))
                db.commit()
            result = read_player(root, player)["servers"]
            self.assertEqual(result[0]["native"]["bedwars1058"]["wins"], 12)
            self.assertEqual(result[0]["native"]["bedwars1058"]["losses"], 4)
            self.assertEqual(result[0]["statistics"], {})
            self.assertFalse(result[0]["online"])
            self.assertEqual(len(bedwars_rows(root)), 1)

    def test_live_bw_cache_precedes_native_database(self):
        player = "9d0575df-b2bd-4a44-8b0e-cec98f42c144"
        with tempfile.TemporaryDirectory() as root:
            directory = Path(root) / "server/bw/plugins/GALStatus/statistics"
            directory.mkdir(parents=True)
            snapshot = dict(schema_version=2, uuid=player, online=True, updated_at=int(time.time()*1000),
                            tracked_online_ms=120000, statistics={"deaths": 3},
                            native={"bedwars1058": {"available": True, "wins": 20}})
            (directory / (player+".json")).write_text(json.dumps(snapshot), encoding="utf-8")
            with patch("mcqq.game_statistics.bedwars_rows", side_effect=AssertionError("database read")):
                data = read_player(root, player)["servers"][0]
            self.assertEqual(data["native"]["bedwars1058"]["wins"], 20)
            self.assertEqual(data["tracked_online_ms"], 120000)

    def test_mysql_queries_use_idempotent_keys_and_bound_values(self):
        player = "9d0575df-b2bd-4a44-8b0e-cec98f42c144"
        with patch("mcqq.game_statistics_history.pymysql.connect") as connect:
            cursor = connect.return_value.__enter__.return_value.cursor.return_value.__enter__.return_value
            history = History({"mysql": {"host": "unused", "database": "disposable"}})
            item = dict(uuid=player, server="survival", updated_at=1000, statistics={"deaths": 1})
            history.save([item, item])
            sql, rows = cursor.executemany.call_args.args
            self.assertIn("INSERT IGNORE", sql)
            self.assertEqual(rows[0], rows[1])
            self.assertEqual(rows[0][:3], ("survival", player, 1000))
            cursor.fetchall.return_value = [(json.dumps(item),)] * 2
            result = history.read(player, 0, 2000, 1)
            self.assertTrue(result["truncated"])
            self.assertEqual(len(result["snapshots"]), 1)
        with self.assertRaises(ValueError):
            History({"mysql": {}}, "invalid;table")

    def test_separate_servers_and_expired_online_state(self):
        player = "9d0575df-b2bd-4a44-8b0e-cec98f42c144"
        with tempfile.TemporaryDirectory() as root:
            for server, age in (("lobby", 0), ("survival", 300000)):
                directory = Path(root) / "server" / server / "plugins/GALStatus/statistics"
                directory.mkdir(parents=True)
                snapshot = dict(schema_version=1, uuid=player, online=True,
                                updated_at=int(time.time() * 1000) - age, statistics={"deaths": 3})
                (directory / (player + ".json")).write_text(json.dumps(snapshot), encoding="utf-8")
            data = read_player(root, player)["servers"]
            self.assertEqual([entry["server"] for entry in data], ["lobby", "survival"])
            self.assertTrue(data[0]["online"])
            self.assertFalse(data[1]["online"])
            self.assertTrue(data[1]["stale"])

    def test_uuid_validation_and_missing_player(self):
        with tempfile.TemporaryDirectory() as root:
            with self.assertRaises(ValueError):
                read_player(root, "../../settings")
            self.assertEqual(read_player(root, "9d0575df-b2bd-4a44-8b0e-cec98f42c144")["servers"], [])
