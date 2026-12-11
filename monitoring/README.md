# PriceIQ Observability & Docker Setup

## Full Stack via Docker Compose
From the repository root (`/home/darsh/Java/Project/PriceIQ`):
```bash
docker compose up --build -d
```
Services started:
- **PostgreSQL 16**: `localhost:5432` (`PriceIQ`)
- **Redis 7**: `localhost:6379` (AOF enabled)
- **Apache Kafka 3.8 (KRaft)**: `localhost:9092`
- **PriceIQ Backend (Spring Boot)**: `http://localhost:8081` (Actuator/Prometheus at `/actuator/prometheus`)
- **PriceIQ Frontend (Nginx + Vite/React)**: `http://localhost:5173`
- **Prometheus**: `http://localhost:9090` (scrapes `backend:8081/actuator/prometheus`)
- **Grafana**: `http://localhost:3000` (`admin` / `admin`, auto-provisions Prometheus datasource and `PriceIQ Reliability, Cache & Search Overview` dashboard)
