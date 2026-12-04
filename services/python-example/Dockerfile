# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

FROM python:3.15.2-slim-trixie@sha256:08a4c22c92b79ec821a7ad49768480039ee5b7accac3955228e75366e30abc8e AS build
ENV UV_COMPILE_BYTECODE=1 UV_LINK_MODE=copy UV_PYTHON_DOWNLOADS=never UV_NO_CACHE=1
RUN pip install --no-cache-dir --root-user-action=ignore uv==0.11.32
WORKDIR /app
COPY services/python-example/pyproject.toml services/python-example/uv.lock services/python-example/.python-version ./
RUN uv sync --locked --no-dev --no-install-project
COPY services/python-example/src/ src/
RUN uv sync --locked --no-dev --no-editable

FROM python:3.15.2-slim-trixie@sha256:08a4c22c92b79ec821a7ad49768480039ee5b7accac3955228e75366e30abc8e
ENV PATH=/app/.venv/bin:$PATH PYTHONUNBUFFERED=1 HOST=0.0.0.0 PORT=8000
COPY --from=build /app/.venv /app/.venv
USER nobody
EXPOSE 8000
CMD ["python", "-m", "python_example"]
