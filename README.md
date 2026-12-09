# E-Commerce Microservices (Beginner-Friendly Spring Boot Architecture)

This repository transforms the original monolithic Spring Boot e-commerce application into a clean, beginner-friendly microservices architecture using **Spring Boot**, **PostgreSQL** (database-per-service), **Redis** (caching), and **Apache Kafka** (event-driven messaging).

> See [MIGRATION_PLAN.md](MIGRATION_PLAN.md) for the Phase 1 inspection report, bug fixes, and service boundary decisions.

---

## Architecture Overview

```text
                         +-----------------------------+
                         |     Client / Postman / curl |
                         +--------------+--------------+
                                        |
         +------------------------------+------------------------------+
         |                              |                              |
         v                              v                              v
+------------------+          +-------------------+          +-------------------+
|   user-service   |          |  product-service  |          |   order-service   |
|    Port: 8081    |          |    Port: 8082     |          |    Port: 8083     |
+--------+---------+          +----+---------+----+          +----+----+----+----+
         |                         |         |                    |    |    |
         v                         v         v                    |    |    |
  +-------------+          +------------+ +--------+              |    |    |
  |   user_db   |          | product_db | | Redis  |              |    |    |
  | (PostgreSQL)|          |(PostgreSQL)| |(Cache) |              |    |    |
  +-------------+          +------------+ +--------+              |    |    |
                                                                  |    |    |
              REST (RestClient) <---------------------------------+    |    |
              [Validate user, product, reduce stock]                   |    |
                                                                       v    v
                                                            +------------+ +--------+
                                                            |  order_db  | | Kafka  |
                                                            |(PostgreSQL)| |(Events)|
                                                            +------------+ +--------+
                                                                           topic: order-created
```

---

## Services & Responsibilities

| Service | Port | Database | Tech Highlights | Responsibilities |
|---|---|---|---|---|
| `user-service` | `8081` | `user_db` | Spring Web MVC, Spring Data JPA, PostgreSQL | User registration, retrieval, updates, deletion, addresses |
| `product-service` | `8082` | `product_db` | Spring Web MVC, Spring Data JPA, **Redis Cache** | Product CRUD, active catalog listing, keyword search, stock reduction |
| `order-service` | `8083` | `order_db` | Spring Web MVC, Spring Data JPA, `RestClient`, **Kafka** | Shopping cart, order creation, order retrieval/status updates, `OrderCreatedEvent` producer & consumer |

### Why is Cart inside `order-service`?
In the original monolith, `CartService` and `OrderService` were tightly coupled during checkout (`createOrder` reads cart items, creates the order, and clears the cart). Keeping `CartItem` in `order-service` avoids creating an unnecessary 4th service and lets checkout run atomically in `order_db`.

### Database Isolation Rules
- One PostgreSQL container (`ecom_postgres`) hosts three separate databases: `user_db`, `product_db`, and `order_db` (created automatically by `docker/postgres/init-databases.sql`).
- **No cross-service JPA relationships or foreign keys**: `order-service` stores plain `userId` and `productId` (`Long`) values and calls `user-service` / `product-service` over REST when validation or stock reduction is needed.

---

## Redis Caching (`product-service`)

`product-service` uses Spring's Cache Abstraction (`@EnableCaching`) backed by Redis (`spring.cache.type=redis`):

- **TTL**: 10 minutes (`spring.cache.redis.time-to-live: 10m`)
- **Serialization**: Human-readable JSON (`RedisSerializer.json()`) with string keys (`product-service::product::<id>`).
- **Annotations used**:
  - `@Cacheable(value = "product", key = "#id")` on `getProductById(id)` — first request queries PostgreSQL and caches in Redis; subsequent requests return from Redis without hitting PostgreSQL.
  - `@Cacheable(value = "products", key = "'all'")` on `getAllProducts()`.
  - `@CachePut(value = "product", key = "#id")` on `createProduct`, `updateProduct`, and `reduceStock` — updates the cache immediately so stale data is never served.
  - `@CacheEvict` on `deleteProduct` (evicts both `"product"` and `"products"`) and on write operations (evicts `"products"` list cache).

---

## Kafka Event Flow (`order-service`)

When an order is placed (`POST /api/orders`):
1. `order-service` validates the user (`user-service`), reserves stock (`product-service`), saves the `Order` in `order_db`, and clears the user's cart.
2. `OrderEventProducer` publishes an `OrderCreatedEvent` (`orderId`, `userId`, `totalAmount`, `createdAt`) as JSON to the `order-created` topic.
3. `OrderEventConsumer` (`@KafkaListener(topics = "order-created", groupId = "order-notification-group")`) consumes the JSON event, logs it, and stores an `OrderNotification` row in `order_db` (viewable at `GET /api/orders/notifications`).

---

## Running Locally

### 1. Start Infrastructure (PostgreSQL, pgAdmin, Redis, Kafka)
```bash
docker compose up -d
```
Wait until PostgreSQL, Redis, and Kafka are up (`docker compose ps`).

> Note: If you previously ran the old `postgres_container` volume without `user_db`, `product_db`, and `order_db`, run `docker compose down -v && docker compose up -d` once so `docker/postgres/init-databases.sql` initializes all three databases cleanly.

### 2. Run the Microservices (in 3 terminals)
```bash
# Terminal 1 - User Service (8081)
cd user-service && mvn spring-boot:run

# Terminal 2 - Product Service (8082)
cd product-service && mvn spring-boot:run

# Terminal 3 - Order Service (8083)
cd order-service && mvn spring-boot:run
```

### 3. Run All Automated Tests (no Docker needed — uses H2 & EmbeddedKafka)
```bash
mvn test
```

---

## Quick End-to-End API Walkthrough (`curl`)

### 1. Create a User (`user-service` - 8081)
```bash
curl -X POST http://localhost:8081/api/users \
  -H "Content-Type: application/json" \
  -d '{
    "firstName": "Yashraj",
    "lastName": "Dev",
    "email": "yashraj@example.com",
    "phone": "9876543210",
    "role": "CUSTOMER",
    "address": {
      "street": "123 MG Road",
      "city": "Pune",
      "state": "MH",
      "country": "India",
      "zipcode": "411001"
    }
  }'
```

### 2. Create a Product & Test Redis Caching (`product-service` - 8082)
```bash
curl -X POST http://localhost:8082/api/products \
  -H "Content-Type: application/json" \
  -d '{
    "name": "Mechanical Keyboard",
    "description": "RGB tactile keyboard",
    "price": 99.99,
    "stockQuantity": 25,
    "category": "Electronics",
    "imageUrl": "https://example.com/keyboard.png"
  }'
```

Query product #1 twice and watch `product-service` logs + Redis:
```bash
curl http://localhost:8082/api/products/1
curl http://localhost:8082/api/products/1

# Inspect cached keys in Redis:
docker exec -it ecom_redis redis-cli keys "*"
```

### 3. Add to Cart & Place Order (`order-service` - 8083)
```bash
# Add item to cart
curl -X POST http://localhost:8083/api/cart \
  -H "Content-Type: application/json" \
  -H "X-User-Id: 1" \
  -d '{"productId": 1, "quantity": 2}'

# View cart
curl http://localhost:8083/api/cart/items -H "X-User-Id: 1"

# Place order (reduces stock, saves order, clears cart, emits Kafka event)
curl -X POST http://localhost:8083/api/orders -H "X-User-Id: 1"

# View Kafka consumer notification saved by OrderEventConsumer
curl http://localhost:8083/api/orders/notifications

# Update order status
curl -X PATCH http://localhost:8083/api/orders/1/status \
  -H "Content-Type: application/json" \
  -d '{"status": "SHIPPED"}'
```

---

## REST API Reference

### User Service (`http://localhost:8081/api/users`)
- `GET /api/users` — List all users
- `GET /api/users/{id}` — Get user by ID
- `POST /api/users` — Create user
- `PUT /api/users/{id}` — Update user
- `DELETE /api/users/{id}` — Delete user

### Product Service (`http://localhost:8082/api/products`)
- `GET /api/products` — List active products (cached)
- `GET /api/products/{id}` — Get product by ID (cached)
- `POST /api/products` — Create product (updates cache)
- `PUT /api/products/{id}` — Update product (updates cache)
- `DELETE /api/products/{id}` — Soft-delete product (evicts cache)
- `GET /api/products/search?keyword=...` — Search active in-stock products
- `PUT /api/products/{id}/reduce-stock?quantity=...` — Reduce stock (updates cache)

### Order Service (`http://localhost:8083`)
- `POST /api/cart` (`X-User-Id` header) — Add item to cart
- `GET /api/cart/items` (`X-User-Id` header) — Get user's cart items
- `DELETE /api/cart/items/{productId}` (`X-User-Id` header) — Remove item from cart
- `DELETE /api/cart` (`X-User-Id` header) — Clear cart
- `POST /api/orders` (`X-User-Id` header) — Place order & publish `order-created` Kafka event
- `GET /api/orders` — List all orders
- `GET /api/orders/{id}` — Get order by ID
- `GET /api/orders/user/{userId}` — List orders for a user
- `PATCH /api/orders/{id}/status` — Update order status
- `GET /api/orders/notifications` — List notifications recorded by the Kafka consumer
