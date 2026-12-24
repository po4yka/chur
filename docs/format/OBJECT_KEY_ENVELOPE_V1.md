# Object Key Envelope v1

> **Status:** Proposed normative format; the 142-byte record layout of §1 is frozen by [ADR-0025](../adr/0025-freeze-the-object-key-envelope-aad.md) and [ADR-0019](../adr/0019-freeze-remaining-v1-record-layouts.md). Deterministic vectors are in [`test-vectors/v1`](../../test-vectors/v1/README.md); the test cases that they do not cover remain outstanding.

`ObjectKeyEnvelopeV1` wraps one random `ObjectKey` under a Security Collection key. It is mutable and stored separately from the immutable media container so collection changes and sharing can rewrap keys without re-encrypting media.

## 1. Structure

The record is exactly 142 bytes. Integers are unsigned big-endian per [`CANONICAL_ENCODING_V1.md`](CANONICAL_ENCODING_V1.md) §2.

```text
offset  size  field                      v1 value
0x00     2    format_version:u16         0x0001
0x02     2    encoding_profile:u16       0x0001
0x04     2    suite_id:u16               0x0001
0x06    16    vault_id                   random, never all zero
0x16    16    collection_id              random, never all zero
0x26     8    collection_epoch:u64       starts at 1
0x2E    16    object_id                  never all zero
0x3E     8    envelope_generation:u64    starts at 1
0x46    24    nonce                      fresh 24 random bytes per seal
0x5E    48    wrapped_object_key         32-byte key plus 16-byte tag
0x8E          end of record
```

This offset table is the authority for the field order; §10 bounds the widths and the 142-byte total.

A reader compares `format_version`, `encoding_profile`, and `suite_id` against the supported values before the AEAD runs, so a modified identifier fails as `UNSUPPORTED_VERSION` or `UNSUPPORTED_SUITE` and can never select a different construction. `suite_id` is additionally inside the AAD of §3. The AAD domain tag is `CHUR\x00OBJECT\x00KEY-ENVELOPE\x00V1`, allocated in [`CANONICAL_ENCODING_V1.md`](CANONICAL_ENCODING_V1.md) §15.5. V1 values for `format_version`, `encoding_profile`, and `suite_id` are allocated in [`CANONICAL_ENCODING_V1.md`](CANONICAL_ENCODING_V1.md) §15; the registry records the allocation and this section is the authority for these envelope bytes.

## 2. Wrapping key

```text
ObjectEnvelopeKey = HKDF-SHA-256(
    IKM     = SecurityCollectionKey[epoch],
    label   = "chur/v1/collection/object-envelope",
    context = collection_id:bytes[16], collection_epoch:u64, object_id:bytes[16],
    length  = 32
)
```

The label is registered in [`../security/KEY_HIERARCHY.md`](../security/KEY_HIERARCHY.md) §3; the extract and expand construction and the `info` tuple are [`../CRYPTOGRAPHY.md`](../CRYPTOGRAPHY.md) §13. The collection key that this derivation consumes is itself unwrapped from [`COLLECTION_KEY_ENVELOPE_V1.md`](COLLECTION_KEY_ENVELOPE_V1.md).

The collection key remains random; HKDF separates envelope use from other future collection-key purposes.

## 3. AAD

```text
aad = CanonicalTuple(
    "CHUR\x00OBJECT\x00KEY-ENVELOPE\x00V1",
    vault_id:bytes[16],
    collection_id:bytes[16],
    collection_epoch:u64,
    object_id:bytes[16],
    suite_id:u16,
    envelope_generation:u64
)
```

This element list, in this order, is the only object-key-envelope AAD, and [`../CRYPTOGRAPHY.md`](../CRYPTOGRAPHY.md) §28 defers to it. The tag is allocated in [`CANONICAL_ENCODING_V1.md`](CANONICAL_ENCODING_V1.md) §15.5 and the tuple encoding is §7.1 there, so the AAD is exactly 93 bytes: a 27-byte tag, then 16, 16, 8, 16, 2, and 8. The order is that of [`COLLECTION_KEY_ENVELOPE_V1.md`](COLLECTION_KEY_ENVELOPE_V1.md) §3 with `object_id` inserted after the collection identifiers, so the two envelope tuples read the same way.

`nonce` and `wrapped_object_key` are not in the AAD: the nonce is an AEAD input and the ciphertext is what the tag already covers. `format_version` and `encoding_profile` are not in the AAD either, because §1 compares them as constants before the AEAD runs. There is no `object_key_version` field in this record or in this tuple: a rewrap of the same object key is an `envelope_generation` increase under §5, and a new object key is a new object.

Substituting an envelope across vaults, collections, epochs, objects, or generations must fail authentication.

## 4. Multiple envelopes

One object may have multiple envelopes when:

- rewrapping from old to new collection epoch;
- accessible through more than one security collection;
- shared to different recipient collection grants;
- migration temporarily retains old and new suites.

The catalog must define which envelopes are active and prevent ambiguous duplicate `(collection_id, epoch, object_id, generation)` tuples.

## 5. Generation

`envelope_generation` increases when the envelope for the same object/collection/epoch is replaced. The highest authenticated active generation wins under catalog transaction rules; lower generations are stale and must not silently replace newer state.

## 6. Creating an envelope

1. obtain authenticated collection key for the epoch;
2. obtain the object's 32-byte key inside Rust;
3. derive envelope key with versioned context;
4. generate fresh 24-byte nonce;
5. encode canonical AAD;
6. seal object key;
7. zeroize derived wrapping key;
8. write envelope in a catalog transaction;
9. read back and verify before retiring prior envelope.

## 7. Moving an object

Moving between security collections:

```text
unwrap ObjectKey with old active envelope
create/verify envelope under destination collection key
commit destination membership/envelope
remove old membership/envelope if policy requires
```

No media container bytes change.

A UI album move does not imply cryptographic rewrap unless the album maps to a different Security Collection.

## 8. Collection rotation

During epoch rotation:

- new objects use the new epoch immediately;
- existing object keys are rewrapped incrementally;
- catalog records track migration state;
- old epoch remains available until every required envelope is migrated and verified;
- crash recovery can resume without duplicating active generations;
- old key destruction follows revocation/backup policy.

## 9. Deletion

Deleting the active envelope contributes to crypto-erasure only when no other reachable envelope or recipient copy can recover the object key. The catalog must enumerate envelope references before claiming erasure.

## 10. Parser limits

- identifiers exactly 16 bytes, nonce exactly 24 bytes, `wrapped_object_key` exactly 48 bytes, whole record exactly 142 bytes;
- supported suite/version only;
- generation and epoch arithmetic checked in `u64`, with `0xFFFFFFFFFFFFFFFF` rejected so an increment always exists;
- no trailing bytes;
- canonical encoding required;
- at most 64 envelopes per object, of which at most 4 are active at once, enforced by the catalog limits in [`CATALOG_SCHEMA_V1.md`](CATALOG_SCHEMA_V1.md) §21.

## 11. Failure behavior

- AEAD failure → `OBJECT_CORRUPT` or a more specific internal envelope error, externally redacted;
- unsupported suite/version → fail closed;
- missing envelope → object inaccessible, not proof that ciphertext is corrupt;
- duplicate active envelope → catalog integrity error;
- stale generation → reject or retain as historical according to migration policy.

## 12. Test vectors

- deterministic valid envelope;
- wrong vault/collection/epoch/object/generation AAD;
- wrong key/nonce/tag;
- all bit flips;
- duplicate/stale generations;
- collection rotation and move;
- multiple active access domains;
- cross-platform Rust/CLI verification;
- parser truncation at every boundary.
