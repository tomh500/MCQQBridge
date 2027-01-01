"""Chat alert candidates. Never echo a match or the original message."""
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
log.setLevel(logging.INFO)

# Only complete statements about the notification mechanism qualify. A report
# or an unrelated trigger appended to one must still go through review.
ALARM_FEEDBACK = re.compile(
    r"(?:现在|以后|这下|那|这个|发|发送|用|再发|这个表情|是不是|应该)*"
    r"(?:⏰|闹钟|鬧鐘)(?:现在|以后|应该|是不是|这个表情|也)*"
    r"(?:不会再?|不再|还会不会|会不会|还会|还要|不应该|不该|怎么还会|怎么又|又)"
    r"(?:再|乱|自动|一直|误|重复)*(?:@|艾特|提醒|通知|触发提醒|触发通知|触发)"
    r"(?:我|服主|群主|管理员|管理)?(?:了|吗|吧|啊|呢|才对|应该|对吧)*")


def alarm_feedback(text):
    return ALARM_FEEDBACK.fullmatch(re.sub(r"[\s\ufe0f，。！？,.!?]", "", text[:128])) is not None and len(text) <= 128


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
    def __init__(self, path, *, qq=False):
        data = yaml.safe_load(Path(path).read_text(encoding="utf-8-sig"))
        self.groups = set(data["groups"])
        self.words = [compact(str(w)) for w in data["words"]]
        self.reviewer = Reviewer(enabled=data.get("llm_review", False) is True)
        self.sounds = [line.lower().split() for line in data["pinyin"]]
        self.patterns = [regex.compile(s) for s in data["regex"]]
        if not all(self.words) or not all(self.sounds) or any(p.search("") for p in self.patterns):
            raise ValueError("empty chat rule")

        self.qq_filter = None
        if qq:
            from .qq_filter import QQFilter
            self.qq_filter = QQFilter(Path(path).parent / "data", data["words"])
            log.info("QQ filter loaded red=%d direct=%d A=%d", self.qq_filter.red_count,
                     len(self.qq_filter.direct), len(self.qq_filter.highest))

    def level(self, text):
        if self.qq_filter and (level := self.qq_filter.level(text)):
            return level
        return "黄线" if self._legacy_matches(text) else None

    def matches(self, text):
        return self.level(text) is not None

    def _legacy_matches(self, text):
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


def configured(cfg, *, qq=False):
    path = cfg.get("chat_alerts_file")
    owners = cfg.get("bot_roles", {}).get("owners", [])
    if not path or len(owners) != 1 or not re.fullmatch("[0-9a-fA-F]{32}", owners[0]):
        return None
    try:
        return Alerts(path, qq=qq)
    except Exception as exc:
        log.error("Chat alerts disabled (%s)", type(exc).__name__)
        return None
