import json

import numpy as np
import pytest
from PIL import Image, ImageDraw, ImageFont

from idv_worker import video
from idv_worker.detectors import cipher_alert
from idv_worker.messaging import parse_request
from idv_worker.profiles import proxy_height, select_profile
from idv_worker.storage import Storage


@pytest.mark.parametrize("size, expected", [
    ((2732, 2048), "pad-4x3"), ((2622, 1206), "phone-19x9"), ((1280, 960), "pad-4x3"), ((1280, 588), "phone-19x9"),
])
def test_selects_profile_by_ratio(size, expected):
    assert select_profile(*size).name == expected


@pytest.mark.parametrize("size", [(1920, 1080), (1080, 1920), (1000, 1000)])
def test_unsupported_ratio_has_no_profile(size):
    assert select_profile(*size) is None


def test_proxy_height_is_even():
    assert proxy_height(2732, 2048) == 960
    assert proxy_height(2622, 1206) == 588


@pytest.mark.parametrize("text, expected", [
    ("해독되지 않은 암호가 5개 남았습니다.", 5),
    ("해독되지 않은 암호가 1 개 남았습니다", 1),
    ("15개 남았습니다", None),
    ("캐폭외지 않은 암호가 5개 낭앙습니다.", 5),
    ("생존자가 탈출구를 열 수 있습니다", 0),
    # 실제 영상에서 나온 인식 결과
    ("생존자가 랄출구를 몇 수 있습니다", 0),
    ("0000 가 랄울구를얻수있습니다", 0),
    ("좀자가 항출구를 연 수 있습니다", 0),
    ("패독되지 않은 암호가 4개 남았습니다.", 4),
    ("지하 통로가 생성 되었습니다", None),
    ("", None),
])
def test_parses_alert_text(text, expected):
    assert cipher_alert.parse(text) == expected


def test_confirms_only_repeated_and_decreasing_values():
    reads = [None, 5, 5, 5, 3, 5, 5, 4, 4, None, 4, 5, 5, 5, 3, 3, 3]

    assert cipher_alert.confirm(reads, fps=1) == [(1000, 5), (7000, 4), (14000, 3)]


def test_long_gap_breaks_the_run():
    scattered = [4] + [None] * 30 + [4] + [None] * 30 + [4]
    assert cipher_alert.confirm(scattered, fps=1) == []

    short_gaps = [4] + [None] * 5 + [4] + [None] * 5 + [4]
    assert cipher_alert.confirm(short_gaps, fps=1) == [(0, 4)]


@pytest.mark.parametrize("remaining", [5, 4, 3, 2, 1])
def test_reads_rendered_alert(remaining):
    """게임 이미지를 쓰지 않고, 같은 문구를 글꼴로 그려 인식 경로를 확인한다."""
    image = Image.new("L", (1020, 96), 40)
    font = ImageFont.truetype("/usr/share/fonts/truetype/nanum/NanumGothic.ttf", 48)
    ImageDraw.Draw(image).text((20, 20), f"해독되지 않은 암호가 {remaining}개 남았습니다.", font=font, fill=235)

    assert cipher_alert.read(np.asarray(image)) == remaining


@pytest.mark.parametrize("key", ["../out", "a/../../out", "/etc/passwd", "", " ", "."])
def test_storage_rejects_unsafe_keys(tmp_path, key):
    with pytest.raises(ValueError):
        Storage(tmp_path).path(key)


def test_storage_writes_atomically_and_readable_by_others(tmp_path):
    storage = Storage(tmp_path)
    storage.write_json("a/b.json", {"x": 1})

    with pytest.raises(RuntimeError):
        with storage.writing("a/b.json") as temp:
            temp.write_text("half")
            raise RuntimeError("중간 실패")

    assert storage.read_json("a/b.json") == {"x": 1}
    assert [p.name for p in (tmp_path / "a").iterdir()] == ["b.json"]
    assert (tmp_path / "a/b.json").stat().st_mode & 0o044 == 0o044


def request(**overrides):
    base = {"schemaVersion": 1, "jobId": 1, "videoKey": "uploads/a.mp4", "outputPrefix": "analysis/1/"}
    return json.dumps(base | overrides).encode()


def test_accepts_contract_request():
    assert parse_request(request())["jobId"] == 1


@pytest.mark.parametrize("body", [
    b"not json", b"[]", request(schemaVersion=2), request(jobId="1"), request(outputPrefix=""), request(videoKey=None),
    request(jobId=-1), request(jobId=True), request(outputPrefix=123), request(outputPrefix="../other/"),
    request(outputPrefix="analysis/2/"), request(videoKey=123), request(videoKey="/etc/passwd"),
    request(videoKey="uploads/../../x"), request(proxyVideoKey=["a"]),
])
def test_rejects_invalid_request(body):
    with pytest.raises(ValueError):
        parse_request(body)


@pytest.mark.parametrize("returncode,errors", [
    (-9, ""), (1, "x.mp4: Permission denied"), (1, "x.mp4: Input/output error"), (1, "Cannot allocate memory"),
    (-11, "Invalid data found when processing input"), (1, ""),
])
def test_unclear_probe_failures_are_not_blamed_on_the_video(returncode, errors):
    with pytest.raises(RuntimeError):
        video._check_probe(returncode, errors)


def test_broken_file_is_blamed_on_the_video():
    with pytest.raises(video.UnreadableVideo):
        video._check_probe(1, "[mov] moov atom not found\nx.mp4: Invalid data found when processing input")
