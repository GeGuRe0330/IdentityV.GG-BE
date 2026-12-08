"""상단 알림 "해독되지 않은 암호가 N개 남았습니다"에서 남은 해독기 수를 읽는다."""

import re
from typing import Iterable

import numpy as np
import pytesseract

VERSION = 1
CIPHERS_TOTAL = 5
# 같은 값이 연속으로 이만큼 읽혀야 믿는다 (1fps라 3초).
CONFIRM_READS = 3
# 알림이 잠깐 가려지는 것은 넘기되, 이보다 오래 못 읽었으면 연속으로 치지 않는다.
MAX_GAP_READS = 5
WHITE_TEXT_THRESHOLD = 170
OCR_TIMEOUT_SECONDS = 10

_REMAINING = re.compile(r"(?<!\d)([0-5])\s*개\s*[남낭]")  # "남"을 "낭"으로 읽기도 한다.
# "생존자가 탈출구를 열 수 있습니다". 인식기가 "탈"을 "랄·항"으로, "열"을 "몇·연·얻"으로 읽어서
# 실제 영상에서도 흔들리지 않은 "출구를" 부분만 본다.
_GATES_OPEN = re.compile(r"[출울]\s*구\s*를")


def parse(text: str) -> int | None:
    if _GATES_OPEN.search(text):
        return 0
    match = _REMAINING.search(text)
    return int(match.group(1)) if match else None


def read(crop: np.ndarray) -> int | None:
    # 흰 글자만 남겨 흰 바탕의 검은 글자로 바꾼다.
    binary = np.where(crop > WHITE_TEXT_THRESHOLD, 0, 255).astype(np.uint8)
    try:
        text = pytesseract.image_to_string(binary, lang="kor", config="--psm 7", timeout=OCR_TIMEOUT_SECONDS)
    except RuntimeError:  # 시간 초과. 그 프레임만 못 읽은 것으로 친다.
        return None
    return parse(text)


def confirm(reads: Iterable[int | None], fps: int = 1) -> list[tuple[int, int]]:
    """(시각 ms, 남은 수) 목록. 남은 수는 줄기만 하므로, 늘어나는 값은 오인식으로 버린다."""
    confirmed: list[tuple[int, int]] = []
    current, run_start, run, last_read = None, 0, 0, 0
    for index, value in enumerate(reads):
        if value is None:
            continue
        if value != current or index - last_read - 1 > MAX_GAP_READS:
            current, run_start, run = value, index, 1
        else:
            run += 1
        last_read = index
        if run == CONFIRM_READS and (not confirmed or value < confirmed[-1][1]):
            confirmed.append((run_start * 1000 // fps, value))
    return confirmed
