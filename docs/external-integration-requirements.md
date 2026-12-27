# External integration scope

## Delivery coordinates

The assignment does not require an address-verification provider. Order creation accepts optional customer-supplied latitude and longitude, validates the pair and geographic bounds, and persists them through Flyway V12. Coordinates are included in the idempotency fingerprint. The service labels the resulting ETA basis as customer-provided and never claims the address was externally verified. When an order has no usable destination or the rider location is stale, delivery ETA is unavailable.

No destination provider adapter is included or required by the current contract.

## Payments

The application implements its signed, timestamped, replay-protected payment webhook contract using the configured `PAYMENT_WEBHOOK_SECRET`. No processor has been selected or connected. To claim compatibility with a real payment processor, provide its event documentation, signing algorithm/header format, sandbox credentials, test payment references, currency/reference semantics, retry/delivery behavior and sandbox environment. The current generic HMAC endpoint contract must be compared with that provider's documented signature scheme before integration. Do not change the configured webhook secret contract or report a provider sandbox test without running it.

## Removed feature integrations

Refund management and settlement are outside the original assignment and have been removed from active Java APIs and workers. Historic V7–V10 migration files remain for Flyway compatibility and preservation of previously stored data. No refund provider integration is part of the current application.
