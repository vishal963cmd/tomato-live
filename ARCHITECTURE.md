# Architecture

Tomato Live is a Spring Boot modular monolith. PostgreSQL/PostGIS stores accounts, orders, payments, restaurant and rider state. Redis stores current rider GEO information and supports the optional isolated request limiter. RabbitMQ carries asynchronous dispatch messages. The application exposes REST APIs, SSE order tracking and grounded support lookup.

When an order becomes READY, the outbox row is written in the same database transaction. A scheduled publisher claims ready rows with `FOR UPDATE SKIP LOCKED`, publishes persistent messages with confirms, and stores retry/dead state. The Rabbit listener acknowledges only after successful dispatch handling; retry/dead routing is configured separately. Offer acceptance uses database locking and assignment constraints with rider capacity checks.

Order creation accepts optional customer-supplied delivery coordinates. V12 persists them on the order and checks coordinate bounds and pairing. They are not externally address-verified. ETA uses a current rider location and either order coordinates or a retained legacy V11 destination row; it uses straight-line distance with configured speed/buffer and labels the result accordingly.

Payment webhook events are HMAC/timestamp checked by the application contract, deduplicated, and applied transactionally. No payment processor adapter is configured. Refund APIs/workers and the optional backup worker were removed from the active scope. Flyway V7–V10 remain unchanged as historical schema for compatibility with existing databases and previously applied checksums.

The support classifier can use an OpenAI-compatible chat endpoint when `AI_API_URL` and `AI_API_KEY` are supplied. It receives verified order status/question and can return only an allowed delay category; the backend remains authoritative for order facts. If the external classifier is unavailable or its response is invalid, the category is UNKNOWN.

The current Compose file defines PostgreSQL/PostGIS, Redis, and RabbitMQ only. The application is built separately from the root Dockerfile. Current runtime and integration limitations are recorded in `PROJECT_STATUS.md`, `docs/release-acceptance.md`, and the scope cleanup report.
