# Changelog

## 1.0.0 (2026-09-25)

First public release, source reconstructed from the original 1.0.0 jar.

- Clamps unsafe positions on login, teleport and movement; cancels entity teleports past the limit.
- Built against the real Paper API. The original jar linked the post-join correction, the teleport fallback and the Paper login hook against signatures that do not exist in Bukkit.
