# OuterTune release-specific Media3 source custody

This release candidate vendors the required Apache-2.0 Media3 composite-build source because the independently recovered source root is not available as a Git object in the original submodule repository. It is not the original upstream commit history.

- Recovered Media3 Git object: `1ed630739a64a629153c859607f01bf2fc3774cb`
- Recovered source tree: `2bdc1aca6afdf0a2a4929efd519b4b96af21bc16`
- Selected file manifest SHA-256: `d9aa7480b6d7317f0cef72ed549f7c39f73bf51bd3aa2a1cd366a58bf5fac7ea`
- Selected exact Git blobs: 1383 (13318609 bytes).
- Release build graph: common, common_ktx, container, database, datasource, datasource_okhttp, decoder, exoplayer, exoplayer_workmanager, extractor, session.

Production source bytes for these modules and composite build configuration are copied verbatim from the recovered tree; upstream Apache license and module notices are retained. Unrelated demo/test media, private profile data, test fixtures, and local recovery notes are excluded from the public release branch. Existing workflow definition is unchanged. This is a release-specific source distribution, not a claim that the complete upstream project history was recovered.
