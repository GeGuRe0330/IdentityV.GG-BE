import json
import os
import tempfile
from contextlib import contextmanager
from pathlib import Path


class Storage:
    """백엔드와 공유하는 저장 폴더. 키는 백엔드의 StorageService와 같은 상대 경로다."""

    def __init__(self, root: Path):
        self.root = root.resolve()

    def path(self, key: str) -> Path:
        if not key or not key.strip() or Path(key).is_absolute():
            raise ValueError(f"잘못된 저장 키: {key!r}")
        resolved = Path(os.path.normpath(self.root / key))
        if resolved == self.root or self.root not in resolved.parents:
            raise ValueError(f"저장 경로를 벗어난 키: {key!r}")
        return resolved

    def exists(self, key: str) -> bool:
        return self.path(key).is_file()

    def read_json(self, key: str):
        return json.loads(self.path(key).read_text(encoding="utf-8"))

    def write_json(self, key: str, value) -> None:
        with self.writing(key) as temp:
            temp.write_text(json.dumps(value, ensure_ascii=False), encoding="utf-8")

    def remove_unfinished(self, prefix: str) -> None:
        """이전 시도가 중간에 죽으며 남긴 임시 파일을 지운다."""
        directory = self.path(prefix)
        if directory.is_dir():
            for temp in directory.glob(".writing-*"):
                temp.unlink(missing_ok=True)

    @contextmanager
    def writing(self, key: str):
        """임시 파일에 다 쓴 뒤 이름을 바꾼다. 읽는 쪽에는 완성된 파일만 보인다."""
        target = self.path(key)
        target.parent.mkdir(parents=True, exist_ok=True)
        handle, name = tempfile.mkstemp(prefix=".writing-", suffix=target.suffix, dir=target.parent)
        os.close(handle)
        temp = Path(name)
        try:
            yield temp
            os.chmod(temp, 0o644)  # mkstemp는 600이라 백엔드가 못 읽는다.
            os.replace(temp, target)
        finally:
            temp.unlink(missing_ok=True)
