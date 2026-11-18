"""Outbound URL check for presigned media downloads (BE-017).

The media gateway is trusted, but its download URL is still data: refusing
internal hosts keeps a bad gateway response from turning this worker into a
proxy for the docker network or the cloud metadata endpoint.
"""

from __future__ import annotations

import ipaddress
from urllib.parse import urlparse

_INTERNAL_SUFFIXES = (".localhost", ".local", ".internal", ".localdomain")


def is_public_https_url(url: str) -> bool:
    parsed = urlparse(url)
    host = (parsed.hostname or "").lower()
    if parsed.scheme != "https" or not host:
        return False
    try:
        return ipaddress.ip_address(host).is_global
    except ValueError:
        pass
    # ponytail: name-based only, a public name resolving to a private IP
    # (DNS rebinding) still passes. Resolve and pin the IP if that matters.
    # Dotless names are docker service names (app, redis, minio).
    return (
        "." in host
        and host != "localhost"
        and not host.endswith(_INTERNAL_SUFFIXES)
    )
