# Android Release Process

This document describes how to version, build, sign, and publish Irminsul Android releases.

## 1. Versioning

The application version is defined in root version.properties:
- VERSION_NAME: user-facing version.
- VERSION_CODE: increasing Android version code.

Increase the version code for every official release. Never reuse or decrease a published version code. Keep the version name and code in the same change.

Debug CI builds use unique development versions derived from the GitHub Actions run number. Re-running an existing workflow run keeps its version code; start a new run for a newer installable Debug build.

## 2. Debug builds and official releases

Debug artifacts are development builds, not official releases. Official releases use a matching version tag and the permanent Release signing key.

The Release workflow must run its required test gate before signing and publication. It must verify the APK signature and publish a checksum with the APK. A successful build does not replace installation testing.

Do not create release tags or publish releases unless the user explicitly requests a release and all prerequisites are verified.

## 3. Signing keys

The current Android application ID is com.irminsul.codex. Preserve the application ID and signing certificates during the product transition unless a separate compatibility plan authorizes a change.

Debug and Release signing certificates are separate. Switching between them may require uninstalling the installed app and can erase app-local data.

Keep permanent signing keys and passwords in secure storage. Never commit a keystore, password, base64 key material, or private signing data. Do not rotate a signing key casually; doing so can prevent in-place updates.

GitHub Actions Release secrets:
- RELEASE_KEYSTORE_BASE64
- RELEASE_KEYSTORE_PASSWORD
- RELEASE_KEY_ALIAS
- RELEASE_KEY_PASSWORD

Keep signing secrets scoped to the signing step. Never print them or expose them through workflow logs.

## 4. Release procedure

1. Complete and review the source changes on main.
2. Update version.properties with the next version and a higher version code.
3. Confirm the required CI and release secrets are configured.
4. Create and push the matching version tag only after the user authorizes the release.
5. Monitor the Release workflow and verify the tagged-source test gate.
6. Verify APK signature and SHA-256 checksum.
7. Download and install the APK on a test Android device.
8. Confirm the app starts and that required user data remains intact.

## 5. Verification and recovery

- Build success does not prove runtime behavior.
- CI emulator tests do not prove physical-device acceptance.
- Verify backups and migration recovery before any schema change that could affect user data.
- Do not use destructive Room migrations as a shortcut.
- Record exact version, commit, workflow run, artifact, signature, and device result for every official release.
