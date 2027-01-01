#!/usr/bin/env python3
"""LuoMaster lifecycle contract. Run as the owner of the user units."""
import logging
import subprocess
import sys
import time

UNITS = {"mcqq-api": "mcqq-api.service", "mcqq-worker": "mcqq-llm-worker.service",
         "mcqq-bot": "mcqq-bot.service", "mcqq-afterglow": "mcqq-afterglow.service"}


def control(action, node):
    if node not in UNITS or action not in ("start", "stop", "status", "recover"):
        return 2
    unit = UNITS[node]

    def call(*args):
        return subprocess.run(["/usr/bin/systemctl", "--user", *args, unit],
                              capture_output=True, text=True, timeout=45)

    def status():
        result = call("show", "--property=ActiveState", "--value")
        if result.returncode:
            return 2
        return {"active": 0, "inactive": 3, "failed": 4}.get(result.stdout.strip(), 2)

    if action == "status":
        return status()
    if action == "recover":
        if status() != 4:
            return 2
        action = "start"
    if call(action).returncode:
        return 2
    for _ in range(30):
        if status() == (0 if action == "start" else 3):
            return 0
        time.sleep(1)
    return 2


if __name__ == "__main__":
    if len(sys.argv) != 3:
        sys.exit(2)
    action, node = sys.argv[1:]
    try:
        code = control(action, node)
    except (OSError, subprocess.TimeoutExpired):
        code = 2
    if node in UNITS and action in ("start", "stop", "status", "recover"):
        logging.warning("LuoMaster action=%s node=%s result=%d", action, node, code)
    sys.exit(code)
