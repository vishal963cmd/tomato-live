# Security notes

Passwords are hashed with BCrypt. Access tokens are signed HS256 JWTs and include a user ID subject and role claim. The request filter validates signatures/expiry and loads the current persisted user role before creating SecurityContext authentication. Token secrets are environment-configured.

Refresh-token rotation and revocation are not implemented yet. Until then login returns an empty refresh-token field; this is an incomplete API contract and must not be treated as production-ready.
