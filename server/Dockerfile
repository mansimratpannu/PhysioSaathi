# syntax=docker/dockerfile:1
#
# The Physio Saathi backup server.
#
#   docker build -t physiosaathi-server server            the image that serves patients
#   docker build --target test -t physiosaathi-test server && docker run --rm physiosaathi-test
#                                                          the same image plus the tests
#
# Most people will not run these by hand: docker-compose.yml builds and runs it, with HTTPS
# in front and a nightly backup beside it. See README.md.

FROM python:3.12-slim AS runtime

ENV PYTHONDONTWRITEBYTECODE=1 \
    PYTHONUNBUFFERED=1 \
    PIP_NO_CACHE_DIR=1 \
    PIP_DISABLE_PIP_VERSION_CHECK=1

WORKDIR /app
COPY requirements.txt .
RUN pip install -r requirements.txt

# Runs as an ordinary user, never root. 10001 is fixed so a backups folder on the host can be
# given to it with: sudo chown 10001:10001 backups
RUN groupadd --system --gid 10001 physio \
    && useradd --system --uid 10001 --gid physio --no-create-home --shell /usr/sbin/nologin physio \
    && mkdir -p /data /backups \
    && chown physio:physio /data /backups \
    && chmod 700 /data /backups

COPY main.py logs.py backup.py ./

# The database lives on /data, which must be a volume: a container's own filesystem is thrown
# away whenever the container is replaced.
ENV PHYSIO_DB=/data/physio.db \
    BACKUP_DIR=/backups \
    PORT=8000
VOLUME ["/data"]
USER physio
EXPOSE 8000

HEALTHCHECK --interval=30s --timeout=5s --start-period=15s --retries=3 \
    CMD ["python", "-c", "import os, urllib.request; urllib.request.urlopen('http://127.0.0.1:%s/v1/health' % os.environ.get('PORT', '8000'), timeout=4)"]

# umask 077: the database and its -wal and -shm files are readable by this user only.
# uvicorn trusts X-Forwarded-For only from the addresses in FORWARDED_ALLOW_IPS (default
# 127.0.0.1, i.e. nobody); docker-compose.yml widens it because only Caddy can reach the app.
CMD ["sh", "-c", "umask 077 && exec uvicorn main:app --host 0.0.0.0 --port \"$PORT\" --no-access-log --no-server-header --timeout-graceful-shutdown 20"]


FROM runtime AS test
USER root
COPY requirements-dev.txt .
RUN pip install -r requirements-dev.txt
COPY test_server.py test_backup.py ./
USER physio
CMD ["python", "-m", "pytest", "-q", "-p", "no:cacheprovider", "test_server.py", "test_backup.py"]


# Last, so that a plain `docker build` (and every host that builds from this file) gets the
# image that serves patients, not the one with the tests in it.
FROM runtime AS final
