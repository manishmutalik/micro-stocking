# 0014. Verification documents in Postgres, encrypted; images in object storage

- Status: Accepted
- Date: 2026-12-16
- Rules: IDN-04, CAT-02, CAT-06

## Context

IDN-04 asks for stockist documents to be encrypted at rest with every view audited. Brand documents
(GST, FSSAI, bank proof) are just as sensitive. The handover stores SKU images in S3, but no bucket or
credentials exist yet.

## Decision

- Stockist and brand documents are encrypted in the application with AES-256-GCM (`DocumentCipher`
  in shared) and stored in Postgres with their IV and key version. The key comes from
  `MICROSTOCK_DOCUMENTS_ENCRYPTION_KEY` (base64 of 32 bytes); the app refuses to start without it.
  The brand bank account number is encrypted the same way; only its last four digits are readable.
- Every document view by anyone writes an `ACCESS` entry to the audit log.
- Product images, logos and banners go through an `ObjectStorage` interface. Until S3 is set up the
  file-system implementation stores them under `catalogue.storage-dir` (`TODO(infra)`).

## Consequences

- Documents are protected even in a database dump; rotating the key needs a re-encryption job, which
  the key-version column allows.
- Documents are capped at 10 MB each (multipart limit), which keeps rows small enough for Postgres.
- Swapping to S3 is one new `ObjectStorage` implementation; image URLs don't change.
