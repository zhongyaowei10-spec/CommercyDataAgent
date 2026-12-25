FROM python:3.12.14-slim

ENV PYTHONDONTWRITEBYTECODE=1 \
    PYTHONUNBUFFERED=1 \
    UV_COMPILE_BYTECODE=1 \
    UV_LINK_MODE=copy \
    UV_PROJECT_ENVIRONMENT=/opt/venv \
    PYTHONPATH=/app/src

WORKDIR /app

RUN python -m pip install --no-cache-dir uv==0.12.5

COPY pyproject.toml uv.lock .python-version ./
RUN uv sync --locked --no-dev --no-install-project

COPY src ./src
COPY protocol ./protocol

RUN mkdir -p /var/lib/commerce/logs && chown -R 10001:10001 /var/lib/commerce/logs

USER 10001

EXPOSE 18229

CMD ["/opt/venv/bin/python", "-m", "uvicorn", "commerce_evaluation.app:app", "--app-dir", "src", "--host", "0.0.0.0", "--port", "18229"]
