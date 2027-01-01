import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch
from datetime import datetime
from mcqq.companion import schedule, ZONE


class Openings(unittest.TestCase):
    def test_daily(self):
        with tempfile.TemporaryDirectory() as root:
            path = Path(root)/"day.db"
            now = datetime(2027,1,2,12,tzinfo=ZONE)
            last = now.timestamp()-11000
            self.assertFalse(schedule(path, now.replace(hour=8), last-20000, []))
            self.assertFalse(schedule(path, now, now.timestamp()-50, []))
            with patch("mcqq.companion.random.SystemRandom.choices",return_value=[720]):
                self.assertFalse(schedule(path,now,last,[]))
                self.assertTrue(schedule(path,now,last,[]))
                self.assertFalse(schedule(path,now,last,[]))
