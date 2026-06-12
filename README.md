# redis-concurrency

Java 17 / Spring Boot 3 demo application showcasing:

- **Redis** as the data store (stock counters, orders, idempotency cache, locks)
- **Concurrency control** — Redis distributed lock (`SET NX PX` + Lua-guarded unlock) and an atomic Lua script for race-free stock deduction (no overselling)
- **Idempotency** — `Idempotency-Key` header; retries return the cached response instead of creating duplicates
- **Spring Security + JWT** — stateless auth, HS256-signed tokens, role-based authorization

## Stack

| Component | Version |
|-----------|---------|
| Java | 17 |
| Spring Boot | 3.2.x |
| Spring Security | 6.x |
| Spring Data Redis (Lettuce) | via Boot |
| JJWT | 0.12.x |

## Running

```bash
# 1. Start Redis
docker compose up -d

# 2. Run the app
./mvnw spring-boot:run   # or: mvn spring-boot:run
```

Configuration via env vars: `REDIS_HOST`, `REDIS_PORT`, `JWT_SECRET` (min 32 chars), `JWT_EXPIRATION_MS`, `SERVER_PORT`.

Demo users (in-memory): `admin/admin123` (ROLE_ADMIN, ROLE_USER), `user/user123` (ROLE_USER).

## API walkthrough

### 1. Login → JWT

```bash
TOKEN=$(curl -s -X POST localhost:8080/api/auth/login \
  -H 'Content-Type: application/json' \
  -d '{"username":"admin","password":"admin123"}' | jq -r .accessToken)
```

### 2. Seed stock (admin only)

```bash
curl -X PUT localhost:8080/api/products/sku-1/stock \
  -H "Authorization: Bearer $TOKEN" \
  -H 'Content-Type: application/json' \
  -d '{"quantity": 100}'
```

### 3. Place an order (idempotent)

```bash
curl -X POST localhost:8080/api/orders \
  -H "Authorization: Bearer $TOKEN" \
  -H "Idempotency-Key: order-abc-001" \
  -H 'Content-Type: application/json' \
  -d '{"productId":"sku-1","quantity":2}'
```

- First call → `201 Created`, stock deducted, response cached in Redis for 24h.
- Retry with the **same** `Idempotency-Key` → `200 OK`, header `X-Idempotent-Replay: true`, **no second deduction**.
- Same key while the first request is still running → `409 Conflict`.

### 4. Check stock

```bash
curl localhost:8080/api/products/sku-1/stock -H "Authorization: Bearer $TOKEN"
```

## How the guarantees work

### Concurrency (no overselling)

`StockService.deduct` runs a single Lua script in Redis:

```lua
local stock = redis.call('GET', KEYS[1])
if stock == false then return -1 end
if tonumber(stock) < tonumber(ARGV[1]) then return -2 end
return redis.call('DECRBY', KEYS[1], ARGV[1])
```

Redis executes scripts atomically, so the check and the decrement can never interleave between two concurrent buyers — even across multiple app instances.

On top of that, `OrderService.placeOrder` wraps the deduct + order-persist steps in a **distributed lock** (`RedisDistributedLock`):

- acquire: `SET lock:product:{id} {randomToken} NX PX {ttl}`
- release: Lua compare-and-delete — only the token owner can release, so an expired/stolen lock is never deleted by a slow client
- bounded wait with retry, lock TTL protects against crashed holders

### Idempotency

`IdempotencyService.execute(user, key, action)`:

1. Cached response in `idempotency:{user}:{key}:response`? → return it (replay).
2. `SETNX` an in-flight marker (short TTL) — if taken, another request with the same key is running → `409`.
3. Run the action, cache the JSON response with TTL, delete the marker.

Keys are scoped per user, so two users can use the same idempotency key safely.

### Security

- Stateless sessions; every request authenticated by `JwtAuthenticationFilter` from the `Authorization: Bearer` header
- Tokens signed with HS256, issuer-checked, expiry-checked
- Passwords hashed with BCrypt
- `/api/auth/**` public; `PUT /api/products/**` requires `ROLE_ADMIN`; everything else requires authentication

## Tests

```bash
mvn test
```

## Project layout

```
src/main/java/com/example/redisconcurrency/
├── config/          SecurityConfig, RedisConfig, AppProperties
├── security/        JwtService, JwtAuthenticationFilter
├── controller/      AuthController, OrderController, ProductController
├── service/         OrderService, StockService
├── idempotency/     IdempotencyService
├── lock/            RedisDistributedLock
├── dto/             request/response records
└── exception/       custom exceptions + GlobalExceptionHandler
```
