# Mobile Harness 24 Delta Updates

Delta updates let an installed Mobile Harness 24 download a small
`.mhdelta` patch instead of the full ~136 MB APK. The app reconstructs the
new APK locally from the currently installed APK, verifies it, and then opens
Android's normal installer. Android still asks the user to confirm; there is
no silent install and no signature-check bypass.

## Bootstrap limitation

A build without the updater cannot apply a delta. The first build that
contains this system must be installed as one final full APK. After that,
future builds can be delivered as patches from the exact installed APK hash.

## How it works

1. The app downloads an HTTPS JSON manifest (max 256 KiB).
2. If the manifest contains a delta, the app hashes
   `applicationInfo.sourceDir` and requires an exact `sourceSha256` match.
3. The `.mhdelta` patch is downloaded to app cache with progress, exact size
   and SHA-256 verification.
4. The patch is applied with streaming copy/literal operations:
   - copy ranges from the installed APK;
   - zlib-compressed literal bytes for changed regions.
5. The reconstructed APK must match `targetSize` and `targetSha256`.
6. Package name, versionCode and signing certificates must match the
   installed app.
7. Only then is Android's installer opened through the existing installer /
   FileProvider path.

If the installed APK hash does not match and the manifest also contains a
full APK URL, the app falls back to the full APK. If no full APK is listed,
it explains that a full update is required.

## MHDELTA1 format

- Magic: `MHDELTA1\0`
- Unsigned LEB128 integers.
- Header: source size, source SHA-256, target size, target SHA-256,
  target versionCode, operation count.
- Operation `1`: copy `length` bytes from source `offset`.
- Operation `2`: insert a zlib-compressed literal with declared raw and
  compressed lengths.

Limits are enforced for patch size, target size, operation count, literal
size, copy bounds, trailing data, decompression output and hash mismatches.
The patch contains no executable code and no signing material.

## Manifest schema

```json
{
  "versionCode": 1212,
  "versionName": "1.0.11-ubuntu24.11-example",
  "patchUrl": "https://github.com/AHMEDHANI77/mobile-harness-24/releases/download/v1212/mobile-harness-1211-to-1212.mhdelta",
  "patchSize": 1234567,
  "patchSha256": "<64 hex chars>",
  "sourceSha256": "<installed APK sha256>",
  "targetSha256": "<new APK sha256>",
  "targetSize": 142000000,
  "fullApkUrl": "https://github.com/AHMEDHANI77/mobile-harness-24/releases/download/v1212/mobile-harness-24-1212.apk",
  "fullSize": 142000000,
  "fullSha256": "<new APK sha256>",
  "releaseNotes": "What changed"
}
```

Default manifest URL:

```text
https://github.com/AHMEDHANI77/mobile-harness-24/releases/latest/download/mobile-harness-update.json
```

The URL can be overridden in Settings → App update. Only HTTPS URLs are
accepted for the manifest, patch and full APK.

## Generating a future update

Keep the exact APK that users currently have installed. A patch is valid
only for that byte-for-byte source APK.

```bash
python3 scripts/generate_delta_update.py \
  old-mobile-harness.apk \
  new-mobile-harness.apk \
  --version-code 1212 \
  --version-name 1.0.11-ubuntu24.11-example \
  --patch-url https://github.com/AHMEDHANI77/mobile-harness-24/releases/download/v1212/mobile-harness-1211-to-1212.mhdelta \
  --patch-out mobile-harness-1211-to-1212.mhdelta \
  --manifest-out mobile-harness-update.json \
  --full-apk-url https://github.com/AHMEDHANI77/mobile-harness-24/releases/download/v1212/mobile-harness-24-1212.apk \
  --release-notes "What changed"
```

The generator prints source/target/patch sizes and hashes, operation counts,
and savings versus the full APK. It is deterministic for the same inputs.

## Publishing steps (requires explicit approval)

Building a patch does not publish anything. To publish a future update:

1. Build and verify the new APK with the same package and signing key.
2. Generate the patch from the exact currently distributed APK.
3. Verify reconstruction byte-for-byte before uploading.
4. Create a GitHub release in `AHMEDHANI77/mobile-harness-24`, for example
   tag `v1212`.
5. Upload three assets:
   - `mobile-harness-update.json`
   - the `.mhdelta` patch named in `patchUrl`
   - the full APK named in `fullApkUrl` (fallback)
6. Make that release the latest release so the default manifest URL resolves.
7. In the app: Settings → App update → Check for update → Download delta
   and install → confirm in Android's installer.

Do not reuse a patch for a different source APK, even if the versionCode is
the same. Rebuilding the same version usually changes bytes and therefore
changes `sourceSha256`.
