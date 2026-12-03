# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
import json
import logging
import os
import sys
from collections.abc import Sequence
from dataclasses import dataclass
from datetime import UTC, datetime

from opentelemetry import trace
from opentelemetry.exporter.otlp.proto.http._log_exporter import OTLPLogExporter
from opentelemetry.exporter.otlp.proto.http.metric_exporter import OTLPMetricExporter
from opentelemetry.exporter.otlp.proto.http.trace_exporter import OTLPSpanExporter
from opentelemetry.instrumentation.logging.handler import LoggingHandler
from opentelemetry.instrumentation.system_metrics import SystemMetricsInstrumentor
from opentelemetry.sdk._logs import LoggerProvider
from opentelemetry.sdk._logs.export import BatchLogRecordProcessor
from opentelemetry.sdk.metrics import MeterProvider
from opentelemetry.sdk.metrics.export import MetricReader, PeriodicExportingMetricReader
from opentelemetry.sdk.metrics.view import DropAggregation, View
from opentelemetry.sdk.resources import SERVICE_NAME, OTELResourceDetector, Resource
from opentelemetry.sdk.trace import TracerProvider
from opentelemetry.sdk.trace.export import BatchSpanProcessor

DEFAULT_SERVICE_NAME = "python-example"

_PYTHON_RUNTIME_METRICS: dict[str, list[str] | None] = {
    "process.cpu.time": ["user", "system"],
    "process.memory.usage": None,
    "process.memory.virtual": None,
    "cpython.gc.collections": None,
    "cpython.gc.collected_objects": None,
    "cpython.gc.uncollectable_objects": None,
}

_DROPPED_HTTP_METRICS = (
    "http.server.active_requests",
    "http.server.request.body.size",
    "http.server.response.body.size",
    "http.server.duration",
    "http.server.request.size",
    "http.server.response.size",
)
_SEMCONV_OPT_IN = "OTEL_SEMCONV_STABILITY_OPT_IN"
_STABLE_HTTP_SEMCONV = frozenset({"http", "http/dup"})

_SEVERITY_TEXTS = (
    (logging.CRITICAL, "FATAL"),
    (logging.ERROR, "ERROR"),
    (logging.WARNING, "WARN"),
    (logging.INFO, "INFO"),
)
_LOG_RECORD_FIELDS = frozenset(vars(logging.LogRecord("", logging.NOTSET, "", 0, "", None, None))) | {
    "message",
    "asctime",
}


@dataclass(frozen=True)
class Telemetry:
    """The OpenTelemetry providers of the service, built only from the standard ``OTEL_*`` variables."""

    resource: Resource
    tracer_provider: TracerProvider
    logger_provider: LoggerProvider
    meter_provider: MeterProvider

    @property
    def service_name(self) -> str:
        return str(self.resource.attributes[SERVICE_NAME])

    def shutdown(self) -> None:
        """Flush the spans, log records and metrics still buffered for export and stop the providers."""
        self.tracer_provider.shutdown()
        self.logger_provider.shutdown()
        self.meter_provider.shutdown()


def configure_telemetry(metric_readers: Sequence[MetricReader] = ()) -> Telemetry:
    """Build the providers, turn on the Python runtime metrics and route the root logger to JSON lines on stdout
    and to the OTel logger provider.

    ``service.name`` defaults to ``python-example``, the service directory name, and ``OTEL_SERVICE_NAME``
    overrides it; the sampler follows ``OTEL_TRACES_SAMPLER`` (``parentbased_always_on`` when unset). The OTLP
    exporters are attached only when ``OTEL_EXPORTER_OTLP_ENDPOINT`` is set; ``metric_readers`` always receive the
    metrics. The only HTTP metric is ``http.server.request.duration``, in the stable semantic conventions: ``http``
    is added to ``OTEL_SEMCONV_STABILITY_OPT_IN`` when missing. Calling it again replaces the log handlers and the
    runtime metrics it installed before.
    """
    _opt_in_stable_http_semconv()
    resource = Resource.create({SERVICE_NAME: DEFAULT_SERVICE_NAME}).merge(OTELResourceDetector().detect())
    tracer_provider = TracerProvider(resource=resource)
    logger_provider = LoggerProvider(resource=resource)
    readers = list(metric_readers)
    if os.environ.get("OTEL_EXPORTER_OTLP_ENDPOINT"):
        tracer_provider.add_span_processor(BatchSpanProcessor(OTLPSpanExporter()))
        logger_provider.add_log_record_processor(BatchLogRecordProcessor(OTLPLogExporter()))
        readers.append(PeriodicExportingMetricReader(OTLPMetricExporter()))
    meter_provider = MeterProvider(
        metric_readers=readers,
        resource=resource,
        views=[View(instrument_name=name, aggregation=DropAggregation()) for name in _DROPPED_HTTP_METRICS],
    )
    telemetry = Telemetry(resource, tracer_provider, logger_provider, meter_provider)
    _route_root_logger(telemetry)
    _instrument_python_runtime(meter_provider)
    return telemetry


def _opt_in_stable_http_semconv() -> None:
    opt_in = [value.strip() for value in os.environ.get(_SEMCONV_OPT_IN, "").split(",") if value.strip()]
    if _STABLE_HTTP_SEMCONV.isdisjoint(opt_in):
        os.environ[_SEMCONV_OPT_IN] = ",".join([*opt_in, "http"])


def _instrument_python_runtime(meter_provider: MeterProvider) -> None:
    instrumentor = SystemMetricsInstrumentor(config=_PYTHON_RUNTIME_METRICS)
    if instrumentor.is_instrumented_by_opentelemetry:
        instrumentor.uninstrument()
    instrumentor.instrument(meter_provider=meter_provider)


class JsonLogFormatter(logging.Formatter):
    """Format a record as one JSON line with ``timestamp`` (RFC 3339, UTC), ``level``, ``message``,
    ``service``, ``trace_id`` and ``span_id`` of the active span, and the record's ``extra`` attributes."""

    def __init__(self, service_name: str) -> None:
        super().__init__()
        self._service_name = service_name

    def format(self, record: logging.LogRecord) -> str:
        attributes = {key: value for key, value in vars(record).items() if key not in _LOG_RECORD_FIELDS}
        line: dict[str, object] = {
            "timestamp": datetime.fromtimestamp(record.created, UTC)
            .isoformat(timespec="milliseconds")
            .replace("+00:00", "Z"),
            "level": _severity_text(record.levelno),
            "message": record.getMessage(),
            "service": self._service_name,
        }
        span_context = trace.get_current_span().get_span_context()
        if span_context.is_valid:
            line["trace_id"] = trace.format_trace_id(span_context.trace_id)
            line["span_id"] = trace.format_span_id(span_context.span_id)
        if record.exc_info and record.exc_info[0] is not None:
            line["exception.type"] = record.exc_info[0].__name__
            line["exception.message"] = str(record.exc_info[1])
            line["exception.stacktrace"] = self.formatException(record.exc_info)
        return json.dumps(attributes | line, default=str)


def _severity_text(levelno: int) -> str:
    return next((name for threshold, name in _SEVERITY_TEXTS if levelno >= threshold), "DEBUG")


class _StdoutJsonHandler(logging.Handler):
    def emit(self, record: logging.LogRecord) -> None:
        try:
            sys.stdout.write(self.format(record) + "\n")
            sys.stdout.flush()
        except Exception:
            self.handleError(record)


def _route_root_logger(telemetry: Telemetry) -> None:
    root = logging.getLogger()
    for handler in [h for h in root.handlers if isinstance(h, _StdoutJsonHandler | LoggingHandler)]:
        root.removeHandler(handler)
    stdout_handler = _StdoutJsonHandler()
    stdout_handler.setFormatter(JsonLogFormatter(telemetry.service_name))
    root.addHandler(stdout_handler)
    root.addHandler(LoggingHandler(logger_provider=telemetry.logger_provider))
    root.setLevel(logging.INFO)
