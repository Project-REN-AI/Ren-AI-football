# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
from collections.abc import Iterator, Mapping
from datetime import timedelta

import pytest
from support.compose import compose_image
from support.ingestion_batches import COMMIT
from support.open_data_source_contract import MATCHES, OpenDataSourceContract, SourceServing
from support.polling import eventually
from support.wiremock import Reply, WireMock
from testcontainers.core.container import DockerContainer

from ingestion.adapters.http_open_data_source import HttpOpenDataSource, open_data_path
from ingestion.domain.open_data_source import (
    OpenDataFile,
    OpenDataFileKind,
    OpenDataFileMissingError,
    OpenDataUnavailableError,
)

MATCHES_PATH = f"/{COMMIT}/data/matches/43/106.json"
CONTENT = b'[{"match_id": 3857256}]'
UNREACHABLE = "http://127.0.0.1:1"


class RecordingSleep:
    """Stands in for ``time.sleep``: records each pause without pausing."""

    def __init__(self) -> None:
        self.pauses: list[float] = []

    def __call__(self, seconds: float) -> None:
        self.pauses.append(seconds)


@pytest.fixture(scope="module")
def server() -> Iterator[WireMock]:
    with DockerContainer(compose_image("wiremock")).with_exposed_ports(8080) as container:
        started = WireMock(f"http://{container.get_container_host_ip()}:{container.get_exposed_port(8080)}")
        eventually(started.healthy, within=timedelta(seconds=60), every=timedelta(milliseconds=200))
        yield started


@pytest.fixture
def wiremock(server: WireMock) -> WireMock:
    server.reset()
    return server


def http_source(base_url: str, *, timeout: timedelta = timedelta(seconds=5)) -> HttpOpenDataSource:
    return HttpOpenDataSource(base_url, first_backoff=timedelta(0), timeout=timeout)


class TestHttpOpenDataSource(OpenDataSourceContract):
    @pytest.fixture
    def source_serving(self, wiremock: WireMock) -> SourceServing:
        def serving(files: Mapping[tuple[str, OpenDataFile], bytes]) -> HttpOpenDataSource:
            for (commit, file), content in files.items():
                wiremock.answer(f"/{commit}/{open_data_path(file)}", Reply(body=content))
            return http_source(wiremock.base_url)

        return serving

    @pytest.fixture
    def unavailable_source(self, wiremock: WireMock) -> HttpOpenDataSource:
        wiremock.answer(MATCHES_PATH, Reply(status=503))
        return http_source(wiremock.base_url)


@pytest.mark.parametrize(
    ("file", "path"),
    [
        (OpenDataFile.competitions(), "data/competitions.json"),
        (MATCHES, "data/matches/43/106.json"),
        (OpenDataFile.of_match(OpenDataFileKind.EVENTS, 3857256), "data/events/3857256.json"),
        (OpenDataFile.of_match(OpenDataFileKind.LINEUPS, 3857256), "data/lineups/3857256.json"),
        (OpenDataFile.of_match(OpenDataFileKind.THREE_SIXTY, 3857256), "data/three-sixty/3857256.json"),
    ],
    ids=[kind.value for kind in OpenDataFileKind],
)
def test_reads_each_kind_of_file_at_its_path_in_the_repository(
    wiremock: WireMock, file: OpenDataFile, path: str
) -> None:
    wiremock.answer(f"/{COMMIT}/{path}", Reply(body=CONTENT))

    assert http_source(wiremock.base_url).read(COMMIT, file) == CONTENT


@pytest.mark.parametrize("status", [500, 502, 503, 504])
def test_retries_a_server_error_until_the_file_comes(wiremock: WireMock, status: int) -> None:
    wiremock.answer(MATCHES_PATH, Reply(status=status), Reply(status=status), Reply(body=CONTENT))

    content = http_source(wiremock.base_url).read(COMMIT, MATCHES)

    assert (content, wiremock.requests_to(MATCHES_PATH)) == (CONTENT, 3)


def test_retries_a_timeout_until_the_file_comes(wiremock: WireMock) -> None:
    wiremock.answer(MATCHES_PATH, Reply(body=CONTENT, delay=timedelta(seconds=3)), Reply(body=CONTENT))

    content = http_source(wiremock.base_url, timeout=timedelta(milliseconds=500)).read(COMMIT, MATCHES)

    assert (content, wiremock.requests_to(MATCHES_PATH)) == (CONTENT, 2)


def test_gives_up_after_four_tries_of_a_server_error(wiremock: WireMock) -> None:
    wiremock.answer(MATCHES_PATH, Reply(status=503))

    with pytest.raises(OpenDataUnavailableError, match="answered 503"):
        http_source(wiremock.base_url).read(COMMIT, MATCHES)

    assert wiremock.requests_to(MATCHES_PATH) == 4


def test_retries_a_body_that_does_not_decode_and_then_fails(wiremock: WireMock) -> None:
    wiremock.answer(MATCHES_PATH, Reply(body=b"not gzip", headers=(("Content-Encoding", "gzip"),)))

    with pytest.raises(OpenDataUnavailableError, match="DecodingError"):
        http_source(wiremock.base_url).read(COMMIT, MATCHES)

    assert wiremock.requests_to(MATCHES_PATH) == 4


@pytest.mark.parametrize(
    ("status", "error"),
    [(404, OpenDataFileMissingError), (403, OpenDataUnavailableError)],
    ids=["missing", "client error"],
)
def test_a_client_error_whose_body_does_not_decode_is_classified_by_its_status_without_a_retry(
    wiremock: WireMock, status: int, error: type[Exception]
) -> None:
    wiremock.answer(MATCHES_PATH, Reply(status=status, body=b"not gzip", headers=(("Content-Encoding", "gzip"),)))

    with pytest.raises(error):
        http_source(wiremock.base_url).read(COMMIT, MATCHES)

    assert wiremock.requests_to(MATCHES_PATH) == 1


def test_a_missing_file_is_not_retried(wiremock: WireMock) -> None:
    with pytest.raises(OpenDataFileMissingError):
        http_source(wiremock.base_url).read(COMMIT, MATCHES)

    assert wiremock.requests_to(MATCHES_PATH) == 1


@pytest.mark.parametrize("status", [400, 403, 429])
def test_a_client_error_fails_without_a_retry(wiremock: WireMock, status: int) -> None:
    wiremock.answer(MATCHES_PATH, Reply(status=status), Reply(body=CONTENT))

    with pytest.raises(OpenDataUnavailableError, match=f"answered {status}"):
        http_source(wiremock.base_url).read(COMMIT, MATCHES)

    assert wiremock.requests_to(MATCHES_PATH) == 1


def test_backs_off_exponentially_with_full_jitter_between_tries(wiremock: WireMock) -> None:
    wiremock.answer(MATCHES_PATH, Reply(status=503))
    sleep = RecordingSleep()
    jitters = iter([0.5, 1.0, 0.25])
    source = HttpOpenDataSource(
        wiremock.base_url, first_backoff=timedelta(seconds=2), sleep=sleep, jitter=lambda: next(jitters)
    )

    with pytest.raises(OpenDataUnavailableError):
        source.read(COMMIT, MATCHES)

    assert sleep.pauses == [1.0, 4.0, 2.0]


def test_an_unreachable_open_data_fails_after_every_try() -> None:
    sleep = RecordingSleep()
    source = HttpOpenDataSource(UNREACHABLE, sleep=sleep, jitter=lambda: 1.0)

    with pytest.raises(OpenDataUnavailableError, match="ConnectError"):
        source.read(COMMIT, MATCHES)

    assert sleep.pauses == [0.5, 1.0, 2.0]


def test_refuses_fewer_than_one_try() -> None:
    with pytest.raises(ValueError, match="attempts must be at least 1, got 0"):
        HttpOpenDataSource(attempts=0)
