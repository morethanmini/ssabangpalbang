# BM_AD_IMAGE storage contract (not deployed/verified)

The existing authenticated Media Gateway HTTP endpoints are reused with **fileUsage=BM_AD_IMAGE**.
This is not FIELD_PHOTO and must not be granted by the member upload API. Private object keys must
start with `bm-images/`; signed PUT/GET destinations must match the operator's explicit HTTPS
storage-host allowlist. No public ACL, redirect, administrator cookie/header, or original public URL.

| Endpoint | Required contract |
|---|---|
| POST /media/upload-url | input fileUsage/contentType/sizeBytes; output matching purpose, uploadKey, HTTPS uploadUrl, method=PUT, requiredHeaders, expectedSizeBytes, future expiresAt |
| POST /media/upload/verify | input fileUsage/uploadKey/s3Key/expectedContentType/expectedSizeBytes; output verified=true, matching purpose/type/size, immutable different s3Key and nonempty etag |
| POST /media/download-url | input purpose/s3Key; output matching purpose/key, HTTPS downloadUrl and future expiresAt |
| POST /media/delete | purpose/key; idempotent, matching purpose/key and deleted=true; 404 is also treated as absent |

Signed client PUT grants must expire no later than the pending asset's 24h retention deadline;
longer grants are rejected so an already-cleaned temporary object cannot be recreated later.
Verify MUST be idempotent per uploadKey: repeated verification returns the same immutable final key,
even after a lost response **and after temporary upload-key deletion**. Delete only removes the
explicitly named object, not its verify mapping or a different final object. Verify 404 after
temporary deletion MUST mean neither a recoverable final mapping nor a source object exists;
unavailable/unknown final lookup MUST fail, not return 404. This lets cleanup remove wrong-size
temporary bytes without claiming an unknown final object was deleted.
The final object cannot be overwritten by the original PUT URL. The
backend registers derivative upload keys in a durable cleanup intent **before** sending bytes and
can resolve/delete both temporary and verified keys on a later retry. Unknown purposes must fail,
not fall back to member/study media. PNG/JPEG only, <=10MiB, destination headers restricted to
Content-Type, Content-MD5, x-amz-checksum-sha256/crc32, x-amz-server-side-encryption.

The backend itself decodes/re-encodes a metadata-free, oriented display copy. Gateway verification
alone is not photo sanitization, rights clearance, privacy anonymization or permission to publish.
Pending and unreferenced uploads become cleanup candidates after 24h; referenced historical display
copies are retained pending team retention policy. Originals are not used as gallery images.

Configuration (values are examples without credentials):

```yaml
ssabangpalbang:
  bm:
    photos:
      enabled: false
      storage-hosts: []
```

An operator must supply actual allowed storage hosts and enable this only after INF-008 has proved
the purpose/immutable verify/delete/CORS contract. Existing MEDIA_GATEWAY configuration remains
separate and unchanged. Missing configuration/provider capabilities return BM_PHOTO_UNAVAILABLE
(503), not a fabricated success. Signed URLs/headers must not be logged or copied into Jira/docs.

Current evidence: local PostgreSQL lifecycle tests and mocked Gateway contract tests only. No claim
of F104 deployment, real storage E2E, public ad feed, or FE-036 full-form completion.
