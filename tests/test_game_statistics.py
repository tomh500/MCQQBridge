import json
from pathlib import Path
import tempfile
import time
import unittest

from mcqq.game_statistics import read_player


class GameStatisticsTests(unittest.TestCase):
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
