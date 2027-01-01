"""Per-turn stdio MCP server. Model SQL only sees a private, disposable projection."""
import hashlib
import json
import os
from pathlib import Path
import shutil
import sqlite3
import sys
import time
import uuid
from contextlib import closing


def snapshot(root):
    db = sqlite3.connect(":memory:")
    db.executescript("""
        CREATE TABLE host(cpu_count,load1,load5,load15,disk_total_bytes,disk_free_bytes);
        CREATE TABLE memory(metric,kib);
        CREATE TABLE files(server,area,filename,bytes,modified_epoch);
        CREATE TABLE saves(player_key,bytes,modified_epoch);
        CREATE TABLE whitelist(player_key,platform,linked,updated_epoch);
        CREATE TABLE usage(created_epoch,model,task,inputs,cached,outputs);
        CREATE TABLE stats(player_key,category,metric,value);
        CREATE TABLE unavailable(source);
    """)
    disk = shutil.disk_usage(root)
    db.execute("INSERT INTO host VALUES(?,?,?,?,?,?)",
               (os.cpu_count(), *os.getloadavg(), disk.total, disk.free))
    for line in Path("/proc/meminfo").read_text().splitlines():
        parts = line.split()
        if parts[-1] == "kB":
            db.execute("INSERT INTO memory VALUES(?,?)", (parts[0][:-1], int(parts[1])))
    salt = os.urandom(16)

    def key(value):
        return hashlib.sha256(salt + uuid.UUID(value).bytes).hexdigest()[:16]

    def missing(name):
        db.execute("INSERT INTO unavailable VALUES(?)", (name,))

    mc = root.parent / "mcserver"
    for name in ("proxy", "lobby", "survival", "bw", "minigames"):
        base = mc/"proxy" if name == "proxy" else mc/"server"/name
        for area, pattern in (("plugins", "*.jar"), ("logs", "*.log*"), ("world/region", "*.mca")):
            folder = base / area
            if not folder.is_dir():
                continue
            for p in folder.glob(pattern):
                try:
                    if not p.is_symlink() and p.is_file():
                        st = p.stat()
                        db.execute("INSERT INTO files VALUES(?,?,?,?,?)",
                                   (name, area, p.name, st.st_size, st.st_mtime))
                except OSError:
                    continue
    world = mc/"server/survival/world"
    for area, old, suffix in (("data","playerdata",".dat"), ("stats","stats",".json")):
        folder = world/"players"/area
        if not folder.is_dir():
            folder = world/old
        if not folder.is_dir():
            missing(area)
            continue
        for p in folder.glob("*"+suffix):
            try:
                if p.is_symlink() or not p.is_file():
                    continue
                pid = key(p.stem)
                st = p.stat()
                if area == "data":
                    db.execute("INSERT INTO saves VALUES(?,?,?)", (pid, st.st_size, st.st_mtime))
                elif st.st_size <= 2000000:
                    for category, rows in json.loads(p.read_bytes())["stats"].items():
                        db.executemany("INSERT INTO stats VALUES(?,?,?,?)",
                                       ((pid, category, k, v) for k,v in rows.items() if type(v) is int))
            except (OSError, ValueError, KeyError, AttributeError):
                missing(area)
    for table, path, sql in (
        ("usage",root/"llm-usage.db","SELECT created,model,task,inputs,cached,outputs FROM agent_usage ORDER BY created DESC LIMIT 10000"),
        ("whitelist",Path(sys.argv[2]),"SELECT game_uuid,platform,bedrock_uuid IS NOT NULL,updated FROM bindings LEFT JOIN links USING(subject)")):
        try:
            with closing(sqlite3.connect(path.resolve().as_uri()+"?mode=ro", uri=True)) as source:
                for row in source.execute(sql):
                    if table == "whitelist":
                        db.execute("INSERT INTO whitelist VALUES(?,?,?,?)", (key(row[0]), *row[1:]))
                    else:
                        db.execute("INSERT INTO usage VALUES(?,?,?,?,?,?)", row)
        except (sqlite3.Error, ValueError):
            missing(table)
    db.commit()
    return db


def query(db, sql):
    if not isinstance(sql, str) or not 1 <= len(sql) <= 3000:
        raise ValueError("Invalid query size")
    db.setlimit(sqlite3.SQLITE_LIMIT_LENGTH, 65536)
    db.setlimit(sqlite3.SQLITE_LIMIT_ATTACHED, 0)
    db.setlimit(sqlite3.SQLITE_LIMIT_COLUMN, 40)
    db.setlimit(sqlite3.SQLITE_LIMIT_LIKE_PATTERN_LENGTH, 256)
    allowed = {sqlite3.SQLITE_READ, sqlite3.SQLITE_SELECT}
    def authorize(op, a, b, *rest):
        if op == sqlite3.SQLITE_FUNCTION and b in (
                "count","sum","avg","min","max","round","datetime","date","time","strftime",
                "unixepoch","lower","upper","like","substr","length","coalesce","abs","nullif","ifnull"):
            return sqlite3.SQLITE_OK
        return sqlite3.SQLITE_OK if op in allowed else sqlite3.SQLITE_DENY
    db.set_authorizer(authorize)
    end = time.monotonic()+1
    db.set_progress_handler(lambda: int(time.monotonic()>end), 1000)
    cur = db.execute(sql)
    rows = cur.fetchmany(51)
    return {"columns":[col[0] for col in cur.description], "rows":rows[:50], "truncated":len(rows)>50}


def serve(db):
    schema = "\n".join(r[0] for r in db.execute("SELECT sql FROM sqlite_master WHERE type='table'"))
    tool = dict(name="query", description="Read-only SQLite server snapshot. Check unavailable first. "
                "player_key is ephemeral. Epoch seconds UTC. usage latest 10000. Rows capped at 50.\n"+schema,
                inputSchema={"type":"object","properties":{"sql":{"type":"string"}},"required":["sql"]},
                annotations={"readOnlyHint":True,"destructiveHint":False,"openWorldHint":False})
    for line in sys.stdin:
        req = json.loads(line)
        if "id" not in req:
            continue
        method = req["method"]
        response = {"jsonrpc":"2.0","id":req["id"]}
        if method == "initialize":
            result = dict(protocolVersion=req["params"]["protocolVersion"], capabilities={"tools":{}},
                          serverInfo={"name":"luo","version":"1.0"})
        elif method == "tools/list":
            result = {"tools":[tool]}
        elif method == "tools/call" and req["params"]["name"] == "query":
            try:
                data = json.dumps(query(db,req["params"]["arguments"]["sql"]), ensure_ascii=False)
                if len(data)>12000:
                    raise ValueError("Result too large, aggregate or narrow it")
                result = dict(content=[dict(type="text",text=data)])
            except (ValueError, KeyError, sqlite3.Error, TypeError) as exc:
                result = dict(isError=True,content=[dict(type="text",text=str(exc)[:160])])
        elif method == "ping":
            result = {}
        else:
            response["error"] = {"code":-32601,"message":"Unsupported method"}
        if "error" not in response:
            response["result"] = result
        print(json.dumps(response),flush=True)


if __name__ == "__main__":
    serve(snapshot(Path(sys.argv[1])))
