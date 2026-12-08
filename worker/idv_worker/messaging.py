"""RabbitMQ 연결. 큐 선언 인자는 백엔드(RabbitConfig)와 같아야 한다."""

import json
import logging
import re
import threading
import time
from concurrent.futures import Future
from concurrent.futures import TimeoutError as FutureTimeout

import pika
from pika.exceptions import AMQPError

from .config import Settings
from .pipeline import SCHEMA_VERSION, Pipeline

log = logging.getLogger(__name__)

REQUEST = "analysis.request"
PROGRESS = "analysis.progress"
RESULT = "analysis.result"
DEAD_LETTER = "analysis.dlq"
DEAD_LETTER_EXCHANGE = "analysis.dlx"
_DEAD_LETTER_ARGUMENTS = {"x-dead-letter-exchange": DEAD_LETTER_EXCHANGE, "x-dead-letter-routing-key": DEAD_LETTER}
_PERSISTENT_JSON = pika.BasicProperties(content_type="application/json", delivery_mode=2)


def declare(channel) -> None:
    channel.exchange_declare(DEAD_LETTER_EXCHANGE, exchange_type="direct", durable=True)
    channel.queue_declare(DEAD_LETTER, durable=True)
    channel.queue_bind(DEAD_LETTER, DEAD_LETTER_EXCHANGE, routing_key=DEAD_LETTER)
    for name in (REQUEST, PROGRESS, RESULT):
        channel.queue_declare(name, durable=True, arguments=_DEAD_LETTER_ARGUMENTS)


_VIDEO_KEY = re.compile(r"(uploads|analysis)/[A-Za-z0-9._/-]+")


def parse_request(body: bytes) -> dict:
    """계약에 맞지 않으면 ValueError. 여기서 거르지 못한 값은 처리 중 예외가 되어 재전달이 반복될 수 있다."""
    request = json.loads(body)
    if not isinstance(request, dict) or request.get("schemaVersion") != SCHEMA_VERSION:
        raise ValueError("지원하지 않는 schemaVersion")
    job_id = request.get("jobId")
    if type(job_id) is not int or job_id <= 0:  # bool은 int의 하위 타입이라 isinstance로는 걸러지지 않는다.
        raise ValueError("잘못된 jobId")
    if request.get("outputPrefix") != f"analysis/{job_id}/":
        raise ValueError("outputPrefix가 jobId와 맞지 않습니다")
    keys = [request.get(name) for name in ("videoKey", "proxyVideoKey")]
    if not any(keys):
        raise ValueError("영상 키가 없습니다")
    for key in keys:
        if key is not None and not (isinstance(key, str) and _VIDEO_KEY.fullmatch(key) and ".." not in key):
            raise ValueError("잘못된 영상 키")
    return request


class ConnectionLost(Exception):
    pass


class Session:
    """RabbitMQ 연결 하나와, 그 연결로 받은 작업 스레드."""

    def __init__(self, connection, channel):
        self.connection = connection
        self.channel = channel
        self.lost = threading.Event()
        self.job: threading.Thread | None = None

    def call(self, action, timeout: float = 30) -> None:
        """pika의 연결은 만든 스레드에서만 써야 해서, 연결 스레드에 맡기고 결과를 기다린다.
        연결이 끊기면 맡긴 일은 실행되지 않으므로 기다리지 않고 바로 실패한다."""
        if self.lost.is_set():
            raise ConnectionLost()
        done: Future = Future()

        def run():
            try:
                action()
                done.set_result(None)
            except Exception as error:
                done.set_exception(error)

        self.connection.add_callback_threadsafe(run)
        deadline = time.monotonic() + timeout
        while True:
            try:
                return done.result(timeout=0.2)
            except FutureTimeout:
                if self.lost.is_set() or time.monotonic() > deadline:
                    raise ConnectionLost()


class Worker:
    """한 번에 하나씩 처리한다. 분석은 별도 스레드에서 돌리고, 연결 스레드는 계속 heartbeat에 응답한다."""

    def __init__(self, settings: Settings, pipeline: Pipeline, connect=None):
        self.settings = settings
        self.pipeline = pipeline
        self.connect = connect or self._connect

    def run_forever(self) -> None:
        while True:
            try:
                self.run_session()
            except AMQPError as error:
                log.warning("RabbitMQ 연결이 끊겼습니다: %r", error)
            time.sleep(5)

    def run_session(self) -> None:
        connection = self.connect()
        channel = connection.channel()
        declare(channel)
        channel.confirm_delivery()
        channel.basic_qos(prefetch_count=1)
        session = Session(connection, channel)
        channel.basic_consume(REQUEST, lambda ch, method, props, body: self._on_request(session, method, body))
        log.info("분석 요청을 기다립니다.")
        try:
            channel.start_consuming()
        finally:
            session.lost.set()
            if session.job is not None:
                # 진행 중인 분석이 끝나기 전에는 새 연결을 만들지 않는다. 그러지 않으면 다시 받은 같은 요청과
                # 이전 분석이 동시에 돌아 같은 파일을 쓴다. 결과는 저장되므로 다시 받으면 보내기만 하면 된다.
                session.job.join()
            self._close_quietly(connection)

    def _connect(self):
        credentials = pika.PlainCredentials(self.settings.rabbitmq_username, self.settings.rabbitmq_password)
        return pika.BlockingConnection(pika.ConnectionParameters(
            host=self.settings.rabbitmq_host, port=self.settings.rabbitmq_port, credentials=credentials,
            heartbeat=60, blocked_connection_timeout=30))

    def _on_request(self, session: Session, method, body: bytes) -> None:
        try:
            request = parse_request(body)
        except ValueError as error:
            log.warning("잘못된 분석 요청을 DLQ로 보냅니다: %s", error)
            session.channel.basic_nack(method.delivery_tag, requeue=False)
            return
        session.job = threading.Thread(target=self._process, args=(session, method.delivery_tag, request), daemon=True)
        session.job.start()

    def _process(self, session: Session, delivery_tag: int, request: dict) -> None:
        job_id = request["jobId"]
        last = [None]

        def publish(queue: str, message: dict) -> None:
            session.call(lambda: session.channel.basic_publish(
                "", queue, json.dumps(message, ensure_ascii=False).encode("utf-8"), _PERSISTENT_JSON,
                mandatory=True))

        def progress(stage: str, percent: int) -> None:
            if last[0] != (stage, percent):
                last[0] = (stage, percent)
                publish(PROGRESS, {"schemaVersion": SCHEMA_VERSION, "jobId": job_id, "stage": stage,
                                   "percent": percent})

        try:
            result = self.pipeline.run(request, progress)
            publish(RESULT, result)
            # 결과를 보낸 뒤에 ack한다. 그 전에 끊기면 요청이 다시 오고, 저장해 둔 결과를 보낸다.
            session.call(lambda: session.channel.basic_ack(delivery_tag))
            log.info("작업 완료: jobId=%s status=%s", job_id, result["status"])
        except Exception:
            # ack하지 않았으므로 연결을 닫으면 요청이 다시 온다.
            log.exception("결과를 전달하지 못했습니다: jobId=%s", job_id)
            self._stop(session)

    @staticmethod
    def _stop(session: Session) -> None:
        if session.lost.is_set():
            return
        try:
            session.connection.add_callback_threadsafe(session.channel.stop_consuming)
        except Exception:
            log.debug("연결이 이미 닫혔습니다.")

    @staticmethod
    def _close_quietly(connection) -> None:
        try:
            connection.close()
        except Exception:
            log.debug("연결이 이미 닫혔습니다.")
