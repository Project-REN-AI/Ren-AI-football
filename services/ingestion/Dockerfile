# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

FROM python:3.13.18-slim-trixie@sha256:168d3a5d10f2152f8e8d77b6843ac82c22a846cfefeef7afdf9aa630404e82a7 AS build
ENV UV_COMPILE_BYTECODE=1 UV_LINK_MODE=copy UV_PYTHON_DOWNLOADS=never UV_NO_CACHE=1
RUN pip install --no-cache-dir --root-user-action=ignore uv==0.11.32
WORKDIR /app
COPY services/ingestion/pyproject.toml services/ingestion/uv.lock services/ingestion/.python-version ./
RUN uv sync --locked --no-dev --no-install-project
COPY services/ingestion/src/ src/
RUN uv sync --locked --no-dev --no-editable

FROM python:3.13.18-slim-trixie@sha256:168d3a5d10f2152f8e8d77b6843ac82c22a846cfefeef7afdf9aa630404e82a7
ENV PATH=/app/.venv/bin:$PATH PYTHONUNBUFFERED=1 HOST=0.0.0.0 PORT=8000 MANAGEMENT_PORT=8001 \
    OPEN_DATA_SCHEMAS_DIR=/app/contracts/statsbomb-open-data
COPY --from=build /app/.venv /app/.venv
COPY contracts/statsbomb-open-data/ /app/contracts/statsbomb-open-data/
USER nobody
EXPOSE 8000 8001
CMD ["python", "-m", "ingestion"]
