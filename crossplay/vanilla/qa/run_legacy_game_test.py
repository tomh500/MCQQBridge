import json
from pathlib import Path
import subprocess

root = Path(__file__).resolve().parents[1]
args = json.loads((root / 'build/runtime-qa-legacy/arguments.json').read_text(encoding='utf-8'))
raise SystemExit(subprocess.run(['C:/Program Files/Java/jdk1.8.0_202/bin/java.exe', *args]).returncode)
