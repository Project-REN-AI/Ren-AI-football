# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
import io
from datetime import timedelta

import urllib3
from minio import Minio
from minio.error import MinioException, S3Error

from ingestion.domain.raw_object_store import RawObjectNotFoundError, RawObjectUnavailableError
from ingestion.domain.raw_record import RawObject

_MISSING = frozenset({"NoSuchKey", "NoSuchBucket"})
_MEDIA_TYPE = "application/json"


class MinioRawObjectStore:
    """RawObjectStore over the ``bucket`` of the MinIO at ``endpoint`` (``host:port``), which ``put`` creates when
    it is missing, each object under the hex SHA-256 of its bytes."""

    def __init__(
        self,
        endpoint: str,
        access_key: str,
        secret_key: str,
        bucket: str,
        *,
        secure: bool = False,
        timeout: timedelta = timedelta(seconds=5),
    ) -> None:
        seconds = timeout.total_seconds()
        self._client = Minio(
            endpoint,
            access_key=access_key,
            secret_key=secret_key,
            secure=secure,
            http_client=urllib3.PoolManager(
                timeout=urllib3.Timeout(connect=seconds, read=seconds), retries=urllib3.Retry(total=0)
            ),
        )
        self._bucket = bucket

    def put(self, content: bytes) -> RawObject:
        kept = RawObject.of(content)
        try:
            if not self._client.bucket_exists(self._bucket):
                self._make_bucket()
            self._client.put_object(self._bucket, kept.key, io.BytesIO(content), len(content), content_type=_MEDIA_TYPE)
        except (MinioException, urllib3.exceptions.HTTPError) as error:
            raise RawObjectUnavailableError(f"MinIO did not keep the object {kept.key}: {error}") from error
        return kept

    def get(self, key: str) -> bytes:
        try:
            response = self._client.get_object(self._bucket, key)
        except S3Error as error:
            if error.code in _MISSING:
                raise RawObjectNotFoundError(f"No object is kept under {key}.") from error
            raise RawObjectUnavailableError(f"MinIO did not serve the object {key}: {error}") from error
        except (MinioException, urllib3.exceptions.HTTPError) as error:
            raise RawObjectUnavailableError(f"MinIO did not serve the object {key}: {error}") from error
        try:
            return response.read()
        except urllib3.exceptions.HTTPError as error:
            raise RawObjectUnavailableError(f"MinIO did not serve the object {key}: {error}") from error
        finally:
            response.close()
            response.release_conn()

    def _make_bucket(self) -> None:
        try:
            self._client.make_bucket(self._bucket)
        except S3Error as error:
            if error.code not in {"BucketAlreadyOwnedByYou", "BucketAlreadyExists"}:
                raise
