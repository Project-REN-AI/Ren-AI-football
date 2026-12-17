# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
from collections.abc import Mapping

import pytest
from support.fake_open_data_source import FakeOpenDataSource
from support.open_data_source_contract import OpenDataSourceContract, SourceServing

from ingestion.domain.open_data_source import OpenDataFile


class TestFakeOpenDataSource(OpenDataSourceContract):
    @pytest.fixture
    def source_serving(self) -> SourceServing:
        def serving(files: Mapping[tuple[str, OpenDataFile], bytes]) -> FakeOpenDataSource:
            source = FakeOpenDataSource()
            for (commit, file), content in files.items():
                source.put(commit, file, content)
            return source

        return serving

    @pytest.fixture
    def unavailable_source(self) -> FakeOpenDataSource:
        return FakeOpenDataSource(available=False)
