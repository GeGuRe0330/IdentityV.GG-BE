"""분석 요청 하나를 처리해 결과 파일과 결과 메시지를 만든다 (worker-contract)."""

import logging
from typing import Callable

from .detectors import cipher_alert
from .profiles import PROXY_WIDTH, ScreenProfile, proxy_height, select_profile
from .storage import Storage
from .video import UnreadableVideo, crop_frames, make_proxy, probe

log = logging.getLogger(__name__)

SCHEMA_VERSION = 1
MAX_ATTEMPTS = 3
SIGNAL_FPS = 1  # 암호 알림은 몇 초씩 떠 있어 1fps로 충분하다.

# 전체 진행률에서 각 단계가 차지하는 구간. 남은 15%는 백엔드의 적재·판정 몫이다.
# 4코어에서 잰 값: 축소본 68~101초, 알림 읽기 10~14초. 감지기가 늘면 다시 잰다.
PROGRESS = {
    "VERIFYING": (0, 1),
    "DOWNSCALING": (1, 74),
    "EXTRACTING_SIGNALS": (74, 83),
    "DETECTING": (83, 84),
    "CROPPING": (84, 84),
    "DONE": (85, 85),
}

Progress = Callable[[str, int], None]


class Pipeline:

    def __init__(self, storage: Storage):
        self.storage = storage

    def run(self, request: dict, progress: Progress) -> dict:
        """결과 메시지를 돌려준다. 처리 오류도 FAILED 결과로 돌려준다."""
        prefix, job_id = request["outputPrefix"], request["jobId"]
        marker = prefix + "result.json"
        if self.storage.exists(marker):
            log.info("이미 완료한 작업이라 결과만 다시 보냅니다: jobId=%s", job_id)
            return self.storage.read_json(marker)

        self.storage.remove_unfinished(prefix)
        stage = ["VERIFYING"]
        warned = []

        def report(name: str, ratio: float = 0.0) -> None:
            stage[0] = name
            start, end = PROGRESS[name]
            try:
                progress(name, int(start + (end - start) * ratio))
            except Exception as error:
                # 진행 알림은 몇 개 빠져도 된다. 전달 실패가 분석 실패로 저장되면 안 된다.
                if not warned:
                    warned.append(True)
                    log.warning("진행 알림을 보내지 못했습니다(분석은 계속): jobId=%s %r", job_id, error)

        try:
            if self._count_attempt(prefix) > MAX_ATTEMPTS:
                # 처리 중에 워커가 반복해서 죽는 영상(메모리 초과 등)이 큐를 막지 않게 한다.
                result = self._failed(job_id, stage[0], "처리 중 워커가 반복해서 중단됐습니다.")
            else:
                result = self._analyze(request, report)
        except Exception as error:  # 어떤 오류든 결과로 알려야 작업이 끝난다.
            log.exception("분석 실패: jobId=%s", job_id)
            result = self._failed(job_id, stage[0], type(error).__name__)

        # 다른 결과 파일을 모두 쓴 뒤 마지막에 쓴다. 이 파일이 있으면 완료다.
        self.storage.write_json(marker, result)
        return result

    def _analyze(self, request: dict, report) -> dict:
        job_id, prefix = request["jobId"], request["outputPrefix"]
        report("VERIFYING")
        proxy_key = request.get("proxyVideoKey")
        source = self.storage.path(proxy_key or request["videoKey"])
        if not source.is_file():
            raise FileNotFoundError("분석할 영상이 없습니다.")
        try:
            info = probe(source)
        except UnreadableVideo:
            return self._verify_failed(job_id, "video", "unreadable")
        profile = select_profile(info.width, info.height)
        if profile is None:
            return self._verify_failed(job_id, "screenRatio", f"{info.width}x{info.height}")

        if proxy_key is None:
            proxy_key = prefix + "proxy.mp4"
            report("DOWNSCALING")
            try:
                with self.storage.writing(proxy_key) as temp:
                    make_proxy(source, temp, proxy_height(info.width, info.height), info.duration_ms,
                               lambda ratio: report("DOWNSCALING", ratio))
            except UnreadableVideo:
                return self._verify_failed(job_id, "video", "undecodable")

        reads = self._read_cipher_alert(self.storage.path(proxy_key), profile, info.duration_ms, report)
        report("DETECTING")
        confirmed = cipher_alert.confirm(reads, SIGNAL_FPS)
        keys = self._write_files(prefix, info.duration_ms, reads, confirmed)
        report("CROPPING")  # 클립은 순간 감지기가 생기면 만든다.
        report("DONE")
        return {
            "schemaVersion": SCHEMA_VERSION,
            "jobId": job_id,
            "status": "DONE",
            "verification": {"passed": True, "mismatches": []},
            "screenProfile": profile.name,
            "proxyVideoKey": proxy_key,
            "durationMs": info.duration_ms,
            "keys": keys,
            "error": None,
        }

    def _read_cipher_alert(self, proxy, profile: ScreenProfile, duration_ms: int, report) -> list[int | None]:
        report("EXTRACTING_SIGNALS")
        total = max(1, duration_ms * SIGNAL_FPS // 1000)
        reads = []
        for crop in crop_frames(proxy, profile.cipher_alert, SIGNAL_FPS, scale=3):
            reads.append(cipher_alert.read(crop))
            report("EXTRACTING_SIGNALS", min(1.0, len(reads) / total))
        return reads

    def _write_files(self, prefix: str, duration_ms: int, reads, confirmed) -> dict:
        # 첫 알림이 5개면 그 시각을 경기 시작으로 본다. 중간부터 녹화한 영상이면 알 수 없다.
        game_start = confirmed[0][0] if confirmed and confirmed[0][1] == cipher_alert.CIPHERS_TOTAL else None
        snapshots = [
            {
                "tMs": time_ms,
                "trigger": "CIPHER_DONE",
                "ciphersDone": cipher_alert.CIPHERS_TOTAL - remaining,
                "cipherProgressPct": None,
                "cipherPartials": None,
                "remainingDecodePct": None,
                "survivors": None,
                "activeEvent": None,
            }
            for time_ms, remaining in confirmed
            if remaining < cipher_alert.CIPHERS_TOTAL
        ]
        keys = {name: f"{prefix}{name}.json" for name in ("signals", "match", "moments", "snapshots")}
        self.storage.write_json(keys["signals"], {
            "schemaVersion": SCHEMA_VERSION,
            "cipherAlert": {"fps": SIGNAL_FPS, "detectorVersion": cipher_alert.VERSION, "remaining": reads},
        })
        self.storage.write_json(keys["match"], {
            "schemaVersion": SCHEMA_VERSION,
            "durationMs": duration_ms,
            "gameStartMs": game_start,
            "ciphersTotal": cipher_alert.CIPHERS_TOTAL,
            "result": None,
            "escapedCount": None,
            "firstChase": None,
        })
        self.storage.write_json(keys["snapshots"], {"schemaVersion": SCHEMA_VERSION, "items": snapshots})
        self.storage.write_json(keys["moments"], {"schemaVersion": SCHEMA_VERSION, "items": []})
        return keys

    def _count_attempt(self, prefix: str) -> int:
        key = prefix + "attempts.json"
        attempts = self.storage.read_json(key)["attempts"] + 1 if self.storage.exists(key) else 1
        self.storage.write_json(key, {"attempts": attempts})
        return attempts

    @staticmethod
    def _verify_failed(job_id: int, field: str, detected: str) -> dict:
        return {
            "schemaVersion": SCHEMA_VERSION,
            "jobId": job_id,
            "status": "VERIFY_FAILED",
            "verification": {"passed": False, "mismatches": [{"field": field, "detected": detected}]},
            "error": None,
        }

    @staticmethod
    def _failed(job_id: int, stage: str, message: str) -> dict:
        return {
            "schemaVersion": SCHEMA_VERSION,
            "jobId": job_id,
            "status": "FAILED",
            "error": {"stage": stage, "message": message},
        }
