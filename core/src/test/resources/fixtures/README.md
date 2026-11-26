# Golden fixtures

Real responses captured from the public Immich demo server (`https://demo.immich.app`, Immich **v3.4.2**,
feature level 2) with read-only calls (`GET`, `POST /auth/login`, `POST /search/*`), trimmed to a few items so
the files stay small. Lists keep their first items, columnar timeline buckets are untouched.

Only two values were replaced, never anything else:

- `auth-login.json`: `accessToken` is `dummy-access-token`.
- `shared-links.json`: `key` is `dummy-shared-link-key`.

| Fixture | Request | DTO |
|---|---|---|
| `auth-login` | `POST /auth/login` | `LoginResponseDto` |
| `server-version`, `server-features`, `server-config` | `GET /server/version`, `/server/features`, `/server/config` | `ServerVersionResponseDto`, `ServerFeaturesDto`, `ServerConfigDto` |
| `public-config`, `user-config` | `GET /public/config`, `/config` | `PublicConfigDto`, `UserConfigDto` |
| `user-me`, `user-preferences` | `GET /users/me`, `/users/me/preferences` | `UserAdminResponseDto`, `UserPreferencesResponseDto` |
| `timeline-buckets` | `GET /timeline/buckets?visibility=timeline&withStacked=true&withPartners=true` | `List<TimeBucketsResponseDto>` |
| `timeline-bucket`, `timeline-bucket-plain` | `GET /timeline/bucket?timeBucket=2025-03-01&withCoordinates=true&...`, `...2025-04-01&...` | `TimeBucketAssetResponseDto` |
| `search-metadata`, `search-metadata-video` | `POST /search/metadata` | `SearchResponseDto` |
| `search-smart` | `POST /search/smart` | `SearchResponseDto` |
| `search-random` | `POST /search/random` | `List<AssetResponseDto>` |
| `search-explore`, `search-cities` | `GET /search/explore`, `/search/cities` | `List<SearchExploreResponseDto>`, `List<AssetResponseDto>` |
| `albums`, `album-info` | `GET /albums`, `/albums/{id}` | `List<AlbumResponseDto>`, `AlbumResponseDto` |
| `people`, `person` | `GET /people?size=10`, `/people/{id}` | `PeopleResponseDto`, `PersonResponseDto` |
| `memories` | `GET /memories` | `List<MemoryResponseDto>` |
| `map-markers` | `GET /map/markers` | `List<MapMarkerResponseDto>` |
| `asset-info` | `GET /assets/{id}` | `AssetResponseDto` (with `exifInfo` and `people`) |
| `shared-links`, `partners`, `tags`, `stacks` | `GET /shared-links`, `/partners?direction=shared-by`, `/tags`, `/stacks` | matching `List<...ResponseDto>` |
| `view-folder-unique-paths` | `GET /view/folder/unique-paths` | `List<String>` |

To refresh them, capture the same calls again and apply the same trimming; the assertions in
`GoldenFixturesTest` pin the values that are expected.
