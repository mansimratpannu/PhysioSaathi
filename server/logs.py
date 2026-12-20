"""
Logging for the backup server: one JSON object per line on stdout.

One line per request (method, route, status, how long it took, a request id) and one line per
error (what kind of error and where in the code). Docker, and every host that runs containers,
collects stdout, so there is no log file to rotate or fill a disk.

What is never logged, on purpose:
- request or response bodies (they hold a patient's plan and history, or a password),
- headers (the Authorization header is a working key to somebody's backup),
- email addresses, tokens, Google id tokens,
- the client's IP address,
- query strings, and any path that is not one of the server's own routes (somebody scanning
  for /wp-admin/... is logged as "other", so nothing a stranger types ends up in the log),
- exception messages. An error is logged as its type and the file:line where it happened,
  never its text, because Python puts values into its error messages and a value here can be
  somebody's email.
"""

import json
import logging
import os
import re
import sys
import time
import traceback
import uuid

from starlette.requests import Request
from starlette.responses import JSONResponse

_REQUEST_ID = re.compile(r"^[A-Za-z0-9._-]{1,64}$")

# Fields a log call may pass with extra={...}. Anything else given there is dropped, so a
# careless extra={"email": ...} later cannot leak into the log.
_ALLOWED_EXTRA = (
    "request_id", "method", "route", "status", "duration_ms", "event", "bytes",
    "backup_file", "kept", "removed", "encrypted",
)


class JsonFormatter(logging.Formatter):
    def format(self, record: logging.LogRecord) -> str:
        entry = {
            "time": time.strftime("%Y-%m-%dT%H:%M:%S", time.gmtime(record.created))
            + f".{int(record.msecs):03d}Z",
            "level": record.levelname.lower(),
            "logger": record.name,
            "message": record.getMessage(),
        }
        for key in _ALLOWED_EXTRA:
            if hasattr(record, key):
                entry[key] = getattr(record, key)
        if record.exc_info and record.exc_info[0] is not None:
            entry["error_type"] = record.exc_info[0].__name__
            frames = traceback.extract_tb(record.exc_info[2])
            entry["where"] = [
                f"{os.path.basename(frame.filename)}:{frame.lineno} in {frame.name}"
                for frame in frames[-6:]
            ]
        return json.dumps(entry, ensure_ascii=False)


_configured = False


def configure() -> None:
    """Sends every logger, uvicorn's included, through the JSON formatter. Safe to call twice."""
    global _configured
    level = os.environ.get("LOG_LEVEL", "INFO").upper()
    root = logging.getLogger()
    if not _configured:
        handler = logging.StreamHandler(sys.stdout)
        handler.setFormatter(JsonFormatter())
        root.handlers[:] = [handler]
        _configured = True
    root.setLevel(level)
    # uvicorn sets up its own plain-text handlers before it imports this app. Take them off so
    # its startup lines and its "Exception in ASGI application" come out as JSON too, without
    # the exception's message.
    for name in ("uvicorn", "uvicorn.error", "uvicorn.access"):
        logger = logging.getLogger(name)
        logger.handlers.clear()
        logger.propagate = True
    # The request log below replaces uvicorn's access log, which prints the client's address
    # and the full path with its query string.
    logging.getLogger("uvicorn.access").setLevel(logging.WARNING)


log = logging.getLogger("physio")


def request_logging(known_routes: set[str]):
    """An HTTP middleware that logs each request and turns a crash into a plain 500."""

    async def middleware(request: Request, call_next):
        incoming = request.headers.get("x-request-id", "")
        request_id = incoming if _REQUEST_ID.match(incoming) else uuid.uuid4().hex[:16]
        route = request.url.path if request.url.path in known_routes else "other"
        started = time.perf_counter()
        try:
            response = await call_next(request)
        except Exception:
            log.error(
                "unhandled error",
                exc_info=True,
                extra={"request_id": request_id, "method": request.method, "route": route},
            )
            response = JSONResponse(
                status_code=500,
                content={"detail": "server error", "request_id": request_id},
            )
        duration_ms = round((time.perf_counter() - started) * 1000, 1)
        response.headers["X-Request-ID"] = request_id
        # A healthcheck every 30 seconds would otherwise be most of the log.
        if not (route == "/v1/health" and response.status_code == 200):
            level = logging.WARNING if response.status_code >= 500 else logging.INFO
            log.log(
                level,
                "request",
                extra={
                    "request_id": request_id,
                    "method": request.method,
                    "route": route,
                    "status": response.status_code,
                    "duration_ms": duration_ms,
                },
            )
        return response

    return middleware
