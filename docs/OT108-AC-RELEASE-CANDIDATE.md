# OuterTune 0.11.1 / versionCode 92 A-C release candidate

This separate candidate branch is based on the existing public main and the separately validated A-C product source. The owner requested the same Android versionCode 92, not a new public stable version or a change to main.

The existing signed release-candidate workflow is retained unchanged. Existing Stable package identity and signing configuration are required; this branch is not a release approval on its own. A normal same-code, same-signer update over the preceding v92 and independent cache/data tests are required before a pre-release is offered.

Independent post-C features are not included in this Stable candidate. Local library and playlist ownership, media/lyrics handling, verified storage management, and data-preservation safety changes are included. The player configuration resource remains at the previously published baseline; no new service-specific configuration mapping is distributed by this branch.

The Media3 composite build ships the exact recovered, licensed release-relevant inputs, with explicit provenance in media/OUTERTUNE_SOURCE_PROVENANCE.md. Private native test media, profile fixtures and their fixture-dependent tests are excluded from this public source; their independent private test results are not replaced by a public test claim. Source code and package build inputs remain separately traceable.
