"""Per-character ufilter matching for QQ. Keep operator dictionaries outside Git."""
import json
from functools import lru_cache

from pypinyin import lazy_pinyin


def normalize(sound):
    if sound.endswith("ng"):
        sound = sound[:-1]
    if sound.startswith(("zh", "ch", "sh")):
        sound = sound[0] + sound[2:]
    return sound


@lru_cache(maxsize=16384)
def fallback(char):
    return normalize(lazy_pinyin(char)[0])


class QQFilter:
    def __init__(self, directory, yellow):
        # Optional first, toneless readings from pinyin 0.10.0, as used by ufilter.
        path = directory / "qq-pinyin.json"
        self.files = set()
        self.readings = None
        if path.exists():
            self.files.add(path)
            mapping = json.loads(path.read_text(encoding="utf-8"))
            self.readings = {c: normalize(sound) for c, sound in mapping.items()}
        self.root = {}
        self.singles = {}
        for word in yellow:
            self.add(str(word), "黄线")
        self.red_count = 0
        path = directory / "qq-red.txt"
        if path.exists():
            self.files.add(path)
            with path.open(encoding="utf-8-sig") as source:
                for line in source:
                    word = line.rstrip("\r\n")
                    if word.strip():
                        self.add(word, "红线")
                        self.red_count += 1
            if not self.red_count:
                raise ValueError("empty QQ red list")

        self.highest = self.load_exact(directory / "qq-a.txt")
        self.direct = self.load_exact(directory / "qq-direct.txt") - self.highest
        for word in self.highest | self.direct:
            self.add(word, "红线")

    def load_exact(self, path):
        if not path.exists():
            return set()
        self.files.add(path)
        words = set(path.read_text(encoding="utf-8-sig").splitlines())
        if not words or any(len(w.strip()) < 2 for w in words):
            raise ValueError("invalid QQ exact list")
        return words

    def highest_hit(self, raw):
        return any(word in raw for word in self.highest)

    def token(self, char):
        if self.readings is None:
            return fallback(char)
        return self.readings.get(char, char)

    def add(self, word, level):
        # A single syllable can cover hundreds of unrelated characters.
        if len(word) == 1:
            self.singles[word] = level
            return
        node = self.root
        for char in word:
            node = node.setdefault(self.token(char), {})
        node[None] = level

    def level(self, text):
        if any(word in text for word in self.direct):
            return "红线直报"
        tokens = list(map(self.token, text))
        result = None
        for start, char in enumerate(text):
            if char in self.singles:
                result = self.singles[char]
                if result == "红线":
                    return result
            node = self.root
            for i in range(start, len(tokens)):
                node = node.get(tokens[i])
                if node is None:
                    break
                # A longer term or later position can still outrank a yellow hit.
                if None in node:
                    result = node[None]
                    if result == "红线":
                        return result
        return result
