"""Run only the explicit QA command prepared by prepare_production.py."""
import json
from pathlib import Path
import subprocess

root = Path(__file__).resolve().parent
command = json.loads((root / 'build/production-command.json').read_text(encoding='utf-8'))
raise SystemExit(subprocess.call(command, cwd=root / 'build/production-1.12.2'))
