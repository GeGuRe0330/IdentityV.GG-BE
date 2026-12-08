import os
from dataclasses import dataclass
from pathlib import Path


@dataclass(frozen=True)
class Settings:
    rabbitmq_host: str
    rabbitmq_port: int
    rabbitmq_username: str
    rabbitmq_password: str
    storage_dir: Path


def from_env() -> Settings:
    storage = Path(os.environ.get("STORAGE_DIR", ""))
    if not storage.is_absolute():
        # 잘못된 곳에 조용히 쓰지 않는다.
        raise SystemExit("STORAGE_DIR에는 절대 경로가 필요합니다.")
    return Settings(
        rabbitmq_host=os.environ.get("RABBITMQ_HOST", "localhost"),
        rabbitmq_port=int(os.environ.get("RABBITMQ_PORT", "5672")),
        rabbitmq_username=os.environ["RABBITMQ_USERNAME"],
        rabbitmq_password=os.environ["RABBITMQ_PASSWORD"],
        storage_dir=storage,
    )
