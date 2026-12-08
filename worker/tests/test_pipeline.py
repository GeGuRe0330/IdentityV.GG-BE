"""ffmpeg로 만든 짧은 영상으로 파이프라인 전체를 돌린다."""

import subprocess

import pytest

from idv_worker.pipeline import Pipeline
from idv_worker.storage import Storage


@pytest.fixture
def storage(tmp_path):
    (tmp_path / "uploads").mkdir()
    return Storage(tmp_path)


def make_video(storage, width, height, seconds=4, key="uploads/a.mp4"):
    subprocess.run(["ffmpeg", "-nostdin", "-loglevel", "error", "-f", "lavfi", "-i",
                    f"color=c=black:s={width}x{height}:d={seconds}:r=30", "-pix_fmt", "yuv420p",
                    str(storage.path(key))], check=True)


def request(job_id=1):
    return {"schemaVersion": 1, "jobId": job_id, "videoKey": "uploads/a.mp4", "outputPrefix": f"analysis/{job_id}/"}


def run(storage, req=None):
    progress = []
    result = Pipeline(storage).run(req or request(), lambda stage, percent: progress.append((stage, percent)))
    return result, progress


def test_analyzes_and_writes_result_files(storage):
    make_video(storage, 1366, 1024)

    result, progress = run(storage)

    assert result["status"] == "DONE", result
    assert result["screenProfile"] == "pad-4x3"
    assert storage.exists(result["proxyVideoKey"])
    match = storage.read_json(result["keys"]["match"])
    assert match["gameStartMs"] is None and 3900 <= match["durationMs"] <= 4100
    assert storage.read_json(result["keys"]["snapshots"]) == {"schemaVersion": 1, "items": []}
    assert storage.read_json(result["keys"]["moments"]) == {"schemaVersion": 1, "items": []}
    stages = [stage for stage, _ in progress]
    assert stages[0] == "VERIFYING" and stages[-1] == "DONE" and "DOWNSCALING" in stages
    percents = [percent for _, percent in progress]
    assert percents == sorted(percents) and percents[-1] == 85


def test_resends_saved_result_without_analyzing_again(storage):
    make_video(storage, 1366, 1024)
    first, _ = run(storage)
    storage.path("uploads/a.mp4").unlink()  # 원본이 지워진 뒤 중복 요청이 온 경우

    again, progress = run(storage)

    assert again == first and progress == []


def test_unsupported_ratio_fails_verification(storage):
    make_video(storage, 1920, 1080)

    result, _ = run(storage)

    assert result["status"] == "VERIFY_FAILED"
    assert result["verification"]["mismatches"] == [{"field": "screenRatio", "detected": "1920x1080"}]


def test_broken_file_fails_verification(storage):
    storage.path("uploads/a.mp4").write_bytes(b"\x00\x00\x00\x18ftypmp42broken")

    result, _ = run(storage)

    assert result["status"] == "VERIFY_FAILED"


def test_missing_video_is_failure(storage):
    result, _ = run(storage)

    assert result["status"] == "FAILED" and result["error"]["stage"] == "VERIFYING"


def test_gives_up_after_repeated_crashes(storage):
    make_video(storage, 1366, 1024)
    storage.write_json("analysis/1/attempts.json", {"attempts": 3})

    result, _ = run(storage)

    assert result["status"] == "FAILED"


def test_removes_files_left_by_a_crashed_attempt(storage):
    make_video(storage, 1366, 1024)
    storage.path("analysis/1/").mkdir(parents=True, exist_ok=True)
    leftover = storage.path("analysis/1/.writing-abc.mp4")
    leftover.write_bytes(b"half")

    run(storage)

    assert not leftover.exists()


@pytest.mark.parametrize("failing_stage", ["VERIFYING", "EXTRACTING_SIGNALS", "DONE"])
def test_progress_delivery_failure_does_not_fail_the_analysis(storage, failing_stage):
    make_video(storage, 1366, 1024)

    def progress(stage, percent):
        if stage == failing_stage:
            raise ConnectionError("진행 알림 전송 실패")

    result = Pipeline(storage).run(request(), progress)

    assert result["status"] == "DONE"
    assert storage.read_json("analysis/1/result.json")["status"] == "DONE"


def test_conversion_failure_keeps_the_original(storage, monkeypatch):
    make_video(storage, 1366, 1024)
    monkeypatch.setattr("idv_worker.video.FFMPEG_THREADS", "not-a-number")  # 정보는 읽히지만 변환이 실패한다.

    result, _ = run(storage)

    assert result["status"] == "FAILED"

