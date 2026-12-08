"""연결이 끊기는 상황을 가짜 연결로 흉내 낸다."""

import json
import threading
import time

from pika.exceptions import AMQPConnectionError

from idv_worker.messaging import Worker


class FakeConnection:
    """start_consuming이 요청 하나를 넘긴 뒤 연결이 끊긴다. 이후 맡긴 콜백은 실행되지 않는다."""

    def __init__(self, body):
        self.body = body
        self.published = []
        self.acked = []

    def channel(self):
        return self

    def add_callback_threadsafe(self, callback):
        pass  # 끊긴 연결: 맡긴 일은 영영 실행되지 않는다.

    def basic_consume(self, queue, on_message):
        self.on_message = on_message

    def start_consuming(self):
        class Method:
            delivery_tag = 1

        self.on_message(self, Method(), None, self.body)
        time.sleep(0.2)
        raise AMQPConnectionError("lost")

    def __getattr__(self, name):
        return lambda *args, **kwargs: None


class SlowPipeline:

    def __init__(self):
        self.finished = threading.Event()

    def run(self, request, progress):
        for step in range(10):
            time.sleep(0.1)
            try:
                progress("DOWNSCALING", step)
            except Exception:
                pass
        self.finished.set()
        return {"status": "DONE"}


def test_waits_for_running_analysis_before_reconnecting_without_blocking_on_dead_connection():
    body = json.dumps({"schemaVersion": 1, "jobId": 1, "videoKey": "uploads/a.mp4",
                       "outputPrefix": "analysis/1/"}).encode()
    pipeline = SlowPipeline()
    worker = Worker(settings=None, pipeline=pipeline, connect=lambda: FakeConnection(body))
    started = time.monotonic()

    try:
        worker.run_session()
    except AMQPConnectionError:
        pass

    assert pipeline.finished.is_set(), "분석이 끝나기 전에 세션이 끝나면 다시 받은 요청과 겹친다"
    assert time.monotonic() - started < 5, "끊긴 연결에 알림을 보내며 30초씩 기다리면 안 된다"
