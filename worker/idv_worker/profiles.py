from dataclasses import dataclass
from pathlib import Path

import yaml

PROXY_WIDTH = 1280


@dataclass(frozen=True)
class ScreenProfile:
    name: str
    ratio: float
    cipher_alert: tuple[int, int, int, int]


def load_profiles(path: Path = Path(__file__).with_name("profiles.yml")):
    data = yaml.safe_load(path.read_text(encoding="utf-8"))
    profiles = [ScreenProfile(name, p["ratio"], tuple(p["cipher_alert"])) for name, p in data["profiles"].items()]
    return profiles, data["tolerance"]


def select_profile(width: int, height: int) -> ScreenProfile | None:
    profiles, tolerance = load_profiles()
    ratio = width / height
    closest = min(profiles, key=lambda p: abs(p.ratio - ratio))
    return closest if abs(closest.ratio - ratio) <= tolerance else None


def proxy_height(width: int, height: int) -> int:
    """1280폭으로 줄였을 때의 높이. 영상 코덱 때문에 짝수로 맞춘다."""
    return round(PROXY_WIDTH * height / width / 2) * 2
