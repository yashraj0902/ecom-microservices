# Migration Plan: E-Commerce Monolith to Microservices

## 1. Phase 1 Inspection Summary (Existing Repository)

Inspected repository: `/home/yashraj/Projects/ecom-application` (`origin: git@github.com:yashraj0902/ecom-microservices.git`).

### Existing Tech Stack
- **Framework**: Spring Boot `4.0.8`, Java `17`, Maven
- **Libraries**: Spring Web MVC, Spring Data JPA, Lombok, Spring Boot Actuator, PostgreSQL driver, H2 (runtime)
- **Infrastructure**: `docker-compose.yml` with `postgres:14` and `pgadmin`

### Existing Entities & Relationships
| Entity | Table | Relationships | Target Service |
|---|---|---|---|
| `User` | `user_table` | `@OneToOne` -> `Address` | `user-service` (`user_db`) |
| `Address` | `addresses` | Owned by `User` | `user-service` (`user_db`) |
| `Product` | `products_table` | Referenced by `CartItem`, `OrderItem` | `product-service` (`product_db`) |
| `CartItem` | `cart_item` | `@ManyToOne` -> `User`, `Product` | `order-service` (`order_db`) |
| `Order` | `order` | `@ManyToOne` -> `User`, `@OneToMany` -> `OrderItem` | `order-service` (`order_db`) |
| `OrderItem` | `order_item` | `@ManyToOne` -> `Product`, `Order` | `order-service` (`order_db`) |

### Existing REST Endpoints
- `UserController` (`/api/users`):
  - `GET /api/users`
  - `GET /api/users/{id}`
  - `POST /api/users`
  - `PUT /api/users/{id}`
- `ProductController` (`/api/products`):
  - `POST /api/products`
  - `PUT /api/products/{id}`
  - `GET /api/products`
  - `DELETE /api/products/{id}` (soft delete: `active = false`)
  - `GET /api/products/search?keyword=...`
- `CartController` (`/api/cart`):
  - `POST /api/cart` (`X-User-Id` header)
  - `DELETE /api/cart/items/{productId}` (`X-User-Id` header)
  - `GET /api/cart/items/userId` (`X-User-ID` header)
- `OrderController` (`/api/orders`):
  - `POST /api/orders` (`X-User-ID` header)

### Bugs & Gaps Identified in Existing Monolith
1. **`UserService.updateUserFromRequest`**: Instantiates `Address` and populates its fields, but never calls `user.setAddress(address)`.
2. **`UserService.maptoUserResponse`**: Does not map `email`, `phone`, or `role` onto `UserResponse`.
3. **`UserController.getUser`**: Uses `ResponseEntity.<User>notFound().build()` instead of `ResponseEntity.<UserResponse>notFound().build()`.
4. **`UserController`**: Missing `DELETE /api/users/{id}` even though `UserService.deleteUser` exists.
5. **`ProductController`**: Missing `GET /api/products/{id}` (needed for single-product retrieval, Redis caching, and `order-service` lookups).
6. **`CartService.addToCart`**: Stores unit price when creating a `CartItem`, but stores `unitPrice * quantity` when incrementing an existing `CartItem`. `OrderService` then multiplies `OrderItem.price * quantity` again, causing wrong totals. Also lacks `product.getActive()` and cumulative stock checks.
7. **`CartService.deleteItemFromCart`**: Calls `userOpt.flatMap(...)` without returning its result and unconditionally returns `false`; also missing `@Transactional` for JPA delete methods (`deleteByUserAndProduct`, `deleteByUser`).
8. **`CartController.getCart`**: Returns raw JPA entity `List<CartItem>` instead of a DTO.
9. **`Order` entity**: Uses default table name `order`, which is a reserved SQL keyword in PostgreSQL; needs `@Table(name = "orders")`.
10. **`OrderController` / `OrderService`**: Missing endpoints to retrieve orders (`GET /api/orders`, `GET /api/orders/{id}`, `GET /api/orders/user/{userId}`) and update order status (`PATCH /api/orders/{id}/status`). Does not decrement product stock upon order placement.
11. **`OrderRequest.java`**: Empty unused DTO class.
12. **`pom.xml`**: Duplicate `h2` dependency and duplicate `<groupId>org.projectlombok</groupId>` tag in `maven-compiler-plugin`.

---

## 2. Target Microservices Architecture

### Service Boundaries & Ports
1. **`user-service`** — Port `8081` — Database `user_db`
   - Entities: `User`, `Address`, `UserRole`
   - Endpoints: `GET /api/users`, `GET /api/users/{id}`, `POST /api/users`, `PUT /api/users/{id}`, `DELETE /api/users/{id}`
2. **`product-service`** — Port `8082` — Database `product_db` — **Redis Cache**
   - Entity: `Product`
   - Endpoints: `POST /api/products`, `GET /api/products`, `GET /api/products/{id}`, `PUT /api/products/{id}`, `DELETE /api/products/{id}`, `GET /api/products/search?keyword=...`, `PUT /api/products/{id}/reduce-stock`
   - Redis: `@Cacheable` (`product`, `products`), `@CachePut`, `@CacheEvict`, 10-minute TTL, JSON serialization.
3. **`order-service`** — Port `8083` — Database `order_db` — **Kafka**
   - Rationale for Cart in Order Service: `CartItem` is tightly coupled to checkout (`createOrder` reads cart, converts to `OrderItem`, and clears cart). Keeping Cart in `order-service` avoids creating an unnecessary 4th service/database while keeping checkout atomic in `order_db`.
   - Entities: `CartItem`, `Order`, `OrderItem`, `OrderStatus`, `OrderNotification` (no JPA cross-service relationships; stores `userId` and `productId` as `Long`).
   - Inter-service REST calls (`RestClient`): calls `user-service` to validate user and `product-service` to validate product/price/stock and reduce stock.
   - Endpoints:
     - Cart: `POST /api/cart`, `GET /api/cart/items` (and `/api/cart/items/userId`), `DELETE /api/cart/items/{productId}`, `DELETE /api/cart`
     - Orders: `POST /api/orders`, `GET /api/orders`, `GET /api/orders/{id}`, `GET /api/orders/user/{userId}`, `PATCH /api/orders/{id}/status`, `GET /api/orders/notifications`
   - Kafka: Publishes `OrderCreatedEvent` (`orderId`, `userId`, `totalAmount`, `createdAt`) to topic `order-created`; consumer logs the event and persists an `OrderNotification` record.

### Infrastructure (`docker-compose.yml`)
- **PostgreSQL 14** (single container, initialized with `user_db`, `product_db`, `order_db` via SQL init script)
- **pgAdmin** (optional DB UI on port `5050`)
- **Redis 7** (port `6379`)
- **Apache Kafka** (KRaft single-node mode on port `9092`, no Zookeeper needed)
