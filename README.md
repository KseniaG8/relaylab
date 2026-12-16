# relaylab v1.0.0

CLI для контролируемого тестирования TURN по UDP: два независимых TURN-клиента
в одном процессе, передача случайных payload через relay, byte-to-byte echo,
Refresh и churn 10 циклов × 5 echo, JSON-отчёт.

## Быстрый старт 

### 1. Поднять coturn (локальный Docker-стенд)

```bash
cp .env.example .env   # надо задать TURN_PASSWORD
docker compose up -d
docker compose ps      
