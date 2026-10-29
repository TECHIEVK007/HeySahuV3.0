# Secret review

No real credential was found by the scans. No credential was printed, sent to a service for validation or committed.
If a real secret is found later: stop publication, revoke/rotate it, remove it from current files and coordinate history cleanup.

Scope: tracked source/assets plus pending nonignored Step 12 files; every blob reachable from all local Git refs
(`git rev-list --objects --all`); decompressed debug APK entries; the shrunk release resource archive; minified release
DEX, staged model assets and native .so content. History covered 277 unique blobs before the Step 12 commit.
No signed release APK/AAB exists, so final release-package scanning is blocked. Ignored machine-local signing/settings
files and files outside this workspace were not inspected for credentials.

Patterns: sk-, Bearer, hf_, AIza literal prefixes plus longer credential-shaped matches. The script prints only redacted
classifications/locations/lengths/fingerprints. No credential-shaped candidate was detected.

| Matches | Classification |
|---|---|
| Bearer in OpenAiCompatibleBrain.kt | Legitimate authorization scheme concatenated with a user-configured key; not a hardcoded credential |
| hf_ in VoiceConfig.kt and compiled equivalents | Legitimate Kokoro Hindi voice identifiers, not Hugging Face tokens |
| Prefix syntax in scanner/review docs | Legitimate detection patterns and explanatory placeholders |
| Bare fragments in model/native/resource content | Code/vocabulary/symbol fragments; no credential-shaped token found |
| Synthetic test settings | Placeholder test data; no production credential found |

Detailed redacted results: ignored dist/step12/secret-scan.json. This review covers the stated files/history, not future
artifacts or external services. Re-scan the actual final APK/AAB before publication. Never commit signing files or credentials.
