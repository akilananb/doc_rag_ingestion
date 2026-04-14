FROM python:3.12-slim
WORKDIR /app
COPY services/parsingworker /app/services/parsingworker
COPY libs/staging-store/python /app/libs/staging-store/python
RUN pip install --no-cache-dir --upgrade pip \
    && pip install --no-cache-dir -e /app/libs/staging-store/python \
    && pip install --no-cache-dir -e '/app/services/parsingworker[staging-db]'
WORKDIR /app/services/parsingworker
ENTRYPOINT ["python", "-m", "parsingworker"]
