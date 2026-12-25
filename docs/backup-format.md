# Quern full backup v1

Use Settings → Account → Full backup without signing in. A backup is a UTF-8
JSON document named `quern-backup-YYYY-MM-DD.json`, limited to 20 MiB
(20,971,520 bytes). Keep the file private. Without a password, metadata, addresses and configured URLs
are readable. **Addon links can contain your personal service keys. Keep this
file private, or add a password.** Import files only from a trusted source.

## Envelope

| Field | Meaning |
| --- | --- |
| `format` | Exact string `quern-backup` |
| `version` | Integer `1` |
| `createdAt` | Unix time in milliseconds |
| `appVersion` | Exporting application's version name |
| `deviceClass` | Exporting hardware class, `tv` or `phone` |
| `encrypted` | Boolean `true` for a protected backup. Absent or `false` for plain section maps. |
| `sections` | Either the plain section map or one encryption envelope covering the entire map |

## Sections

The ordinary sections use the decoded [account sync payloads](account-sync-format.md).
No account session, sync revision or Quern encryption key is transferred.

| Name | Contents |
| --- | --- |
| `settings` | Shared settings in `values` |
| `settings_tv`, `settings_phone` | Hardware preferences in `values`. Local exports include both keys. The class unavailable locally has empty values. Import applies only the destination hardware class. |
| `profiles` | Profile IDs, names and appearance. The active profile stays local. |
| `addons` | Manifests, enabled state, order, `hiddenCatalogKeys` and `homeRowOrder` |
| `collections` | Version 1 collection set and folders |
| `plugins` | HTTPS repositories, choices, consent and deletion records. Scripts and runtime state are excluded. Restoring uses normal repository validation and allowlists. |
| `favorites`, `progress` | Live items and tombstones by profile and content ID. Server artwork uses the server URL sanitizer. `lastStreamUrl` is excluded. |
| `servers` | `formatVersion: 1` and a `servers` array with `id`, `type`, `name`, clean `baseUrl` and `enabled`. IDs link credentials to servers. |
| `secrets` | Optional credentials included inside the protected section map |

Downloaded media and image caches are excluded. The portable settings code,
`QUERN1:` and legacy JSON import remain separate.

## Password protection

Select **Include keys and passwords** and enter the same nonblank password
twice. The writer adds the sync secrets object containing user keys,
server credentials, tracking credentials and profile PIN hashes. The built-in
metadata key is excluded. Encrypt the entire UTF-8 JSON section map, including
all manifest URLs and secrets, as a single message. Only the envelope and
top-level file metadata remain visible. No counts are shown until authentication.

Each field below is standard Base64. Decode before use.

| Field | Decoded value |
| --- | --- |
| `kdf` | UTF-8 text `PBKDF2-HMAC-SHA256` |
| `iterations` | UTF-8 decimal text `210000` |
| `salt` | 16 fresh random bytes |
| `iv` | 12 fresh random bytes |
| `ciphertext` | AES-256-GCM ciphertext followed by the 16-byte authentication tag |

Derive 32 bytes from the UTF-8 password using the stated KDF and salt.
Use UTF-8 `quern-backup:1:sections` as additional authenticated data.
Five failed attempts block decryption for 30 seconds in the current process.
An incorrect password or failed tag verification makes the entire protected
file unavailable for both modes. No data is written.

Earlier v1 files can contain a plaintext map with only `secrets` encrypted
using AAD `quern-backup:1:secrets`. Those files expose configuration URLs.
They remain readable. A wrong password skips legacy secrets in Merge and
cancels Replace. Export again with a password to protect all sections.

## Transfer and restore

On phones, save or open with the system document picker. Share grants read
access to a temporary FileProvider URI. Generated share files are removed
at next startup. On TV, scan the QR and pair, then open **Backup** on the
phone. Use trusted Wi-Fi only. The local HTTP connection has no transport
encryption, so the companion takes no passwords or API keys (addon links,
which can contain personal keys, still travel over it): its download
is always a backup without `secrets` and without password protection, and it
refuses protected files and files that contain `secrets`. The page checks this
before uploading. Import those files on a phone. Backup operations require
the paired browser's session cookie and its `X-Quern-Token` header. Upload
creates a single-use preview valid for five minutes. A newer preview replaces
it. Cookie-only requests cannot access backup operations. Downloading and
restoring also need approval on the TV; a refusal changes nothing and leaves
the preview usable.

Review live counts, skipped sections and key availability before confirming.
Invalid file headers or oversized files are rejected. Unknown fields are
ignored. A failed section is reported independently. Room changes use
section transactions. There is no file-wide rollback across Room, settings
and the vault. Restoring missing manifests may require network access.

**Merge** is the default. Timestamped items use the newest update, with
deletion winning ties. Public server entries cannot redirect existing
credentials by reusing a local ID.

**Replace** requires the exact word `Replace`. Before clearing data, the
reader checks the applicable sections, verifies credentials if present,
decodes collections and plugin choices and fetches every addon manifest,
including already installed ones. Replace requires an active network even
when there are no manifests. A missing or invalid required section or
failed fetch cancels the operation without changing local data or scheduling
an upload. The result identifies the failed section. Only after those checks
does the writer clear local data, including keys, and apply the prepared
records without fetching manifests again. Sign-in is retained. Normal sync
runs after success if signed in. An interrupted write blocks subsequent
section uploads until a successful Replace or account reset. This operation
never requests deletion of the account.
