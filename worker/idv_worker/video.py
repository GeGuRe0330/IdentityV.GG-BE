import json
import logging
import os
import subprocess
import tempfile
from dataclasses import dataclass
from pathlib import Path
from typing import Callable, Iterator

import numpy as np

from .profiles import PROXY_WIDTH

# 스레드가 많을수록 메모리를 더 쓴다. 배포 서버(4코어)에 맞춘다.
FFMPEG_THREADS = int(os.environ.get("FFMPEG_THREADS", "4"))
PROBE_TIMEOUT_SECONDS = 60
# ffprobe가 이렇게 말할 때만 파일이 망가진 것으로 본다. 영상 검증 실패는 원본 삭제로 이어진다.
BROKEN_FILE_ERRORS = ("Invalid data found when processing input", "moov atom not found")

log = logging.getLogger(__name__)


class UnreadableVideo(Exception):
    pass


@dataclass(frozen=True)
class VideoInfo:
    width: int
    height: int
    duration_ms: int


def _check_probe(returncode: int, errors: str) -> None:
    if returncode == 0:
        return
    if returncode > 0 and any(sign in errors for sign in BROKEN_FILE_ERRORS):
        raise UnreadableVideo("영상 파일이 망가졌습니다.")
    log.error("ffprobe 실패 (%s): %s", returncode, errors[-2000:])
    raise RuntimeError("영상 정보를 확인하지 못했습니다.")


def probe(path: Path) -> VideoInfo:
    command = ["ffprobe", "-v", "error", "-select_streams", "v:0",
               "-show_entries", "stream=width,height:stream_side_data=rotation:format=duration",
               "-of", "json", str(path)]
    try:
        result = subprocess.run(command, capture_output=True, text=True, timeout=PROBE_TIMEOUT_SECONDS)
    except subprocess.TimeoutExpired as error:
        # 느린 디스크일 수도 있다. 영상 탓이라고 확신할 수 없으면 처리 오류로 둔다(원본이 남는다).
        raise RuntimeError("영상 정보를 읽는 데 너무 오래 걸립니다.") from error
    _check_probe(result.returncode, result.stderr)
    try:
        data = json.loads(result.stdout)
        stream = data["streams"][0]
        width, height = int(stream["width"]), int(stream["height"])
        duration_ms = int(float(data["format"]["duration"]) * 1000)
    except (ValueError, KeyError, IndexError) as error:
        raise UnreadableVideo("영상 정보를 읽을 수 없습니다.") from error
    rotation = next((abs(int(s["rotation"])) for s in stream.get("side_data_list", []) if "rotation" in s), 0)
    if rotation % 180 == 90:  # 회전 정보가 있으면 ffmpeg가 돌려서 내보내므로 가로세로를 바꾼다.
        width, height = height, width
    if width <= 0 or height <= 0 or duration_ms <= 0:
        raise UnreadableVideo("영상 정보를 읽을 수 없습니다.")
    return VideoInfo(width, height, duration_ms)


def make_proxy(source: Path, target: Path, height: int, duration_ms: int,
               on_progress: Callable[[float], None]) -> None:
    """보관·재생용 축소본: 1280폭 30fps H.264 CRF 30, 소리 없음."""
    command = ["ffmpeg", "-nostdin", "-loglevel", "error", "-y",
               "-threads", str(FFMPEG_THREADS), "-i", str(source), "-an",
               "-vf", f"fps=30,scale={PROXY_WIDTH}:{height}",
               "-c:v", "libx264", "-preset", "veryfast", "-crf", "30", "-pix_fmt", "yuv420p",
               "-threads", str(FFMPEG_THREADS),
               "-movflags", "+faststart", "-progress", "pipe:1", "-nostats", "-f", "mp4", str(target)]
    # 오류 출력은 파일로 받는다. 파이프로 두고 읽지 않으면 가득 차서 ffmpeg가 멈춘다.
    with tempfile.TemporaryFile() as errors:
        with subprocess.Popen(command, stdout=subprocess.PIPE, stderr=errors, text=True) as process:
            for line in process.stdout:
                key, _, value = line.strip().partition("=")
                if key == "out_time_us" and value.isdigit():
                    on_progress(min(1.0, int(value) / 1000 / duration_ms))
        if process.returncode != 0:
            errors.seek(0)
            tail = errors.read()[-2000:].decode("utf-8", "replace")
            log.error("ffmpeg 변환 실패 (%s): %s", process.returncode, tail)
            # 정보는 읽힌 영상이라 영상 탓인지 알 수 없다. 처리 오류로 두어 원본을 남긴다.
            raise RuntimeError("영상을 변환하지 못했습니다.")


def crop_frames(path: Path, box: tuple[int, int, int, int], fps: int, scale: int) -> Iterator[np.ndarray]:
    """지정한 영역만 fps 간격의 흑백 프레임으로 읽는다. i번째 프레임의 시각은 i/fps초."""
    x, y, width, height = box
    out_width, out_height = width * scale, height * scale
    command = ["ffmpeg", "-nostdin", "-loglevel", "error", "-i", str(path),
               "-vf", f"fps={fps},crop={width}:{height}:{x}:{y},scale={out_width}:{out_height}",
               "-pix_fmt", "gray", "-f", "rawvideo", "pipe:1"]
    with subprocess.Popen(command, stdout=subprocess.PIPE) as process:
        size = out_width * out_height
        while len(chunk := process.stdout.read(size)) == size:
            yield np.frombuffer(chunk, dtype=np.uint8).reshape(out_height, out_width)
    if process.returncode != 0:
        raise UnreadableVideo("프레임을 읽을 수 없습니다.")
