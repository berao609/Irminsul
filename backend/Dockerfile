FROM python:3.12-slim

ENV PYTHONDONTWRITEBYTECODE=1 \
    PYTHONUNBUFFERED=1 \
    IRMINSUL_DATABASE_PATH=/data/irminsul.db

WORKDIR /service
COPY pyproject.toml .
COPY irminsul_backend ./irminsul_backend
RUN pip install --no-cache-dir .
RUN useradd --create-home --uid 10001 irminsul && mkdir -p /data && chown -R irminsul:irminsul /data
USER irminsul

EXPOSE 8000
CMD ["uvicorn", "irminsul_backend.app:create_app", "--factory", "--host", "0.0.0.0", "--port", "8000"]
