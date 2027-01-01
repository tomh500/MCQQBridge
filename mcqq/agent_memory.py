"""Manage existing group memory without copying personal data to another store."""
import hashlib
import json
import time

from .group_ai import vector
from .group_agent import quality


def key(member, summary):
    return hashlib.sha256((member + "\0" + summary).encode()).hexdigest()[:16]


def manage(history, group, action, ident="", value="", days=0):
    mysql = getattr(history, "mysql", None)
    if mysql:
        import pymysql
        connection = pymysql.connect(**mysql)
    else:
        connection = getattr(history, "local", history).connect()
    table = "mcqq_group_ai_memory" if mysql else "group_ai_memory"
    with connection as db:
        cur = db.cursor()

        def execute(query, params):
            cur.execute(query.replace("?", "%s") if mysql else query, params)

        if action == "expire":
            if days > 0:
                execute(f"DELETE FROM {table} WHERE group_id=? AND created<?", (group, time.time()-days*86400))
                db.commit()
            return
        if not mysql:
            cur.execute("BEGIN IMMEDIATE")
        execute(f"SELECT member_id,summary FROM {table} WHERE group_id=? ORDER BY created DESC"
                + (" FOR UPDATE" if mysql else ""), (group,))
        rows = cur.fetchall()
        if action == "list":
            start = int(ident or 0)
            return "\n".join(f"{key(m, s)} {s[:130]}" for m, s in rows[start:start+10]) or "暂无记忆。"
        member = ""
        if action != "add":
            matches = [(m, s) for m, s in rows if key(m, s) == ident]
            if len(matches) != 1:
                return "未找到唯一记忆。"
            member, old = matches[0]
        if action != "delete" and (not quality(value) or (member, value) in rows):
            return "内容重复或未通过记忆筛选。"
        if action in ("delete", "edit"):
            if mysql:
                execute(f"DELETE FROM {table} WHERE group_id=? AND member_id=? AND digest=?",
                        (group, member, hashlib.sha256(old.encode()).digest()))
            else:
                execute(f"DELETE FROM {table} WHERE group_id=? AND member_id=? AND summary=?", (group, member, old))
        if action in ("edit", "add"):
            args = (group, member, value, json.dumps(vector(value)), time.time())
            if mysql:
                execute(f"INSERT INTO {table}(group_id,member_id,summary,embedding,created,digest) VALUES(?,?,?,?,?,?)",
                        (*args, hashlib.sha256(value.encode()).digest()))
            else:
                execute(f"INSERT INTO {table}(group_id,member_id,summary,embedding,created) VALUES(?,?,?,?,?)", args)
        db.commit()
        return "记忆已更新。"
