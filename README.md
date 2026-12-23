# fluxgate
Plug-play-api-gateway

## Run locally
Needs JDK 21 (`JAVA_HOME` must point to it), Node 24 and Docker.

```bash
cp .env.example .env          # then set POSTGRES_PASSWORD
docker compose up -d
./mvnw -B verify
```

The services read environment variables, not `.env`, so export it first (bash or Git Bash):

```bash
set -a; source .env; set +a
java -jar gateway/target/gateway-0.0.1-SNAPSHOT.jar                        # :8080
java -jar user-service/target/user-service-0.0.1-SNAPSHOT.jar              # :8081
java -jar analytics-service/target/analytics-service-0.0.1-SNAPSHOT.jar    # :8082
```

Run each service in its own terminal. Health is at `/actuator/health`.

## Frontend

```bash
cd frontend
npm ci
npm start                     # http://localhost:4200
npm test -- --watch=false
```
