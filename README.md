# fluxgate
Plug-play-api-gateway

## Run locally
Needs JDK 21 (`JAVA_HOME` must point to it), Node 24 and Docker.

```bash
cp .env.example .env          # then set POSTGRES_PASSWORD, JWT_PRIVATE_KEY and FLUXGATE_INTERNAL_TOKEN (see below)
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

## JWT signing key (user-service)

user-service will not start without `JWT_PRIVATE_KEY`: an RSA private key (2048 bits or more) as one
line of base64. Generate your own and keep it in `.env`, which is git-ignored. Never commit it.

PowerShell, using the OpenSSL that ships with Git for Windows (adjust the path if Git is elsewhere).
The key goes straight into `.env` without a separate key file:

```powershell
$openssl = "C:\Program Files\Git\usr\bin\openssl.exe"
$pem = & $openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:2048
$key = ($pem | Where-Object { $_ -notmatch '-----' }) -join ''
Add-Content .env "`r`nJWT_PRIVATE_KEY=$key"
```

Git Bash, macOS or Linux:

```bash
echo "JWT_PRIVATE_KEY=$(openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:2048 | grep -v -- ----- | tr -d '\r\n')" >> .env
```

To run user-service from PowerShell, load `.env` into the session first:

```powershell
Get-Content .env | Where-Object { $_ -match '^\s*[^#\s][^=]*=' } | ForEach-Object {
    $name, $value = $_ -split '=', 2
    Set-Item "env:$($name.Trim())" $value.Trim()
}
java -jar user-service/target/user-service-0.0.1-SNAPSHOT.jar
```

Changing the key makes existing access tokens invalid; clients get new ones by refreshing.

For local route targets such as `http://localhost:9000`, set `SSRF_ALLOWED_HOSTS=localhost`.

## Internal service credential

user-service will not start without `FLUXGATE_INTERNAL_TOKEN`, a random secret of at least 32
characters that the gateway sends on `/internal/**` calls. Put one in `.env`:

```bash
echo "FLUXGATE_INTERNAL_TOKEN=$(openssl rand -hex 32)" >> .env
```

## Frontend

```bash
cd frontend
npm ci
npm start                     # http://localhost:4200
npm test -- --watch=false
```
