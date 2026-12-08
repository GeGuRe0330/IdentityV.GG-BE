import logging

from . import config
from .messaging import Worker
from .pipeline import Pipeline
from .storage import Storage


def main() -> None:
    logging.basicConfig(level=logging.INFO, format="%(asctime)s %(levelname)s %(name)s %(message)s")
    logging.getLogger("pika").setLevel(logging.WARNING)
    settings = config.from_env()
    Worker(settings, Pipeline(Storage(settings.storage_dir))).run_forever()


if __name__ == "__main__":
    main()
