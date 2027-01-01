import sqlite3
import unittest
from mcqq.luo_mcp import query


class DataTest(unittest.TestCase):
    def test_analytic_query(self):
        db = sqlite3.connect(":memory:")
        self.addCleanup(db.close)
        db.executescript("CREATE TABLE a(k); CREATE TABLE b(k); INSERT INTO a VALUES(1),(2); INSERT INTO b VALUES(2);")
        self.assertEqual(query(db, "SELECT count(*) FROM a JOIN b USING(k)")["rows"], [(1,)])
        for stmt in ("DELETE FROM a", "ATTACH ':memory:' AS extra", "PRAGMA database_list",
                     "SELECT load_extension('x')", "SELECT * FROM a; DROP TABLE a"):
            with self.assertRaises(sqlite3.Error):
                query(db, stmt)
        self.assertEqual(query(db, "SELECT count(*) FROM a")["rows"], [(2,)])
