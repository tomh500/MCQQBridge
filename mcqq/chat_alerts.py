"""Owner-only notices. Never return a match, chat text or sender identity."""
import logging
import re
import unicodedata
from functools import lru_cache
from pathlib import Path

import regex
import yaml
from pypinyin import Style, pinyin
from .chat_alert_review import Reviewer

NOTICE = "可能有待处理事项"
log = logging.getLogger(__name__)


def compact(text):
    text = re.sub(r"§[0-9a-fk-orx]", "", text, flags=re.I)
    text = unicodedata.normalize("NFKD", text.casefold()).lower()
    return "".join(c for c in text if c.isalnum() or c == "⏰")


@lru_cache(maxsize=8192)
def readings(c):
    if c.isascii():
        return (c,)
    return tuple(pinyin(c, style=Style.NORMAL, heteronym=True)[0])


def sounds_like(text, syllables):
    # Keep reachable character offsets instead of expanding all polyphonic combinations.
    starts = range(len(text))
    for sound in syllables:
        ends = set()
        for i in starts:
            if i >= len(text):
                continue
            if text.startswith(sound, i):
                end = i + len(sound)
                ends.add(end)
                if sound.isalpha() and text[end:end+1] in set("012345"):
                    ends.add(end + 1)
            elif sound in readings(text[i]):
                ends.add(i + 1)
            elif sound == "1000" and re.match("[1一壹幺][0零〇o]{3}", text[i:i+4]):
                ends.add(i + 4)
        if not ends:
            return False
        starts = ends
    return True


class Alerts:
    def __init__(self, path):
        data = yaml.safe_load(Path(path).read_text(encoding="utf-8-sig"))
        self.groups = set(data["groups"])
        self.words = [compact(str(w)) for w in data["words"]]
        self.reviewer = Reviewer(enabled=data.get("llm_review", False) is True)
        self.sounds = [line.lower().split() for line in data["pinyin"]]
        self.patterns = [regex.compile(s) for s in data["regex"]]
        if not all(self.words) or not all(self.sounds) or any(p.search("") for p in self.patterns):
            raise ValueError("empty chat rule")

    def matches(self, text):
        value = compact(text[:2000])
        # Latin abbreviations must not match inside unrelated words or identifiers.
        latin = unicodedata.normalize("NFKD", text[:2000].casefold())
        if any((re.search(r"(?<![a-z0-9])" + r"[\W_]*".join(map(re.escape, w)) + r"(?![a-z0-9])", latin)
                if w.isascii() and w.isalpha() else w in value) for w in self.words):
            return True
        try:
            if any(p.search(value, timeout=0.01) for p in self.patterns):
                return True
        except TimeoutError:
            log.warning("Chat alert regex timeout")
        return any(sounds_like(value, line) for line in self.sounds)


def configured(cfg):
    path = cfg.get("chat_alerts_file")
    owners = cfg.get("bot_roles", {}).get("owners", [])
    if not path or len(owners) != 1 or not re.fullmatch("[0-9a-fA-F]{32}", owners[0]):
        return None
    try:
        return Alerts(path)
    except Exception as exc:
        log.error("Chat alerts disabled (%s)", type(exc).__name__)
        return None
