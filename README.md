<div align="center">

<img src="docs/banner.png" alt="RockKemono" width="100%" />

<img src="https://img.shields.io/badge/Kotlin-7F52FF?style=for-the-badge&logo=kotlin&logoColor=white" alt="badge" />
<img src="https://img.shields.io/badge/v1.1.2-2ea44f?style=for-the-badge&logo=github&logoColor=white" alt="badge" />
<img src="https://img.shields.io/badge/144%20files-0ea5e9?style=for-the-badge&logo=files&logoColor=white" alt="badge" />
<img src="https://img.shields.io/badge/android-6366f1?style=for-the-badge" alt="badge" />
<img src="https://img.shields.io/badge/download--manager-6366f1?style=for-the-badge" alt="badge" />
<img src="https://img.shields.io/badge/gallery-6366f1?style=for-the-badge" alt="badge" />

</div>

---

# RockKemono

A native Android client for [kemono.cr](https://kemono.cr/) — browse the post feed, open a
creator, search and filter by tag, view the full gallery and video attachments, and download
them to your own folder. Built with Kotlin and plain Android views; no web wrapper, no ads,
no analytics.

> The app talks to the site's public `/api/v1` endpoints. All content belongs to the original
> creators and is hosted by kemono.cr; RockKemono only displays and downloads what the API
> returns.

---

## Screenshots

| Home | Navigation | Explore |
| :--: | :--------: | :-----: |
| ![Home](docs/screenshots/01_home.png) | ![Drawer](docs/screenshots/02_drawer.png) | ![Explore](docs/screenshots/03_explore.png) |

| Search | Post detail | Saved |
| :----: | :---------: | :---: |
| ![Search](docs/screenshots/04_search.png) | ![Detail](docs/screenshots/05_detail.png) | ![Saved](docs/screenshots/06_saved.png) |

| History | Downloads | Settings |
| :-----: | :-------: | :------: |
| ![History](docs/screenshots/07_history.png) | ![Downloads](docs/screenshots/08_downloads.png) | ![Settings](docs/screenshots/09_settings.png) |

| Creator search | Quit confirmation |
| :------------: | :--------------: |
| ![Creators](docs/screenshots/10_creators.png) | ![Exit](docs/screenshots/11_exit.png) |

These are not mock-ups: the tests in `ScreenshotTest` inflate the real layouts, run the real
activities, and draw the live view tree to PNG. Only remote cover images are replaced with
locally generated gradients, because the test JVM has no network.

---

## Features

**Browse**
- Latest-post feed with a collapsing brand header and infinite scroll.
- Popular-tag cloud, tap a tag to open its post list.
- Keyword search across post titles and tags, with a **Posts / Creators** switch.
- **Platform filter** — narrow any search to one of the nine mirrored sites
  (patreon, fanbox, gumroad, discord, fantia, boosty, subscribestar, dlsite, afdian).
- **Creator search** over the full directory of 108k artists, matched on display name or
  handle, with a one-tap jump to that creator's page.
- Creator pages: avatar, post count and the creator's full post history.
- **Random discovery** from the home toolbar: *Random post* (dice icon) opens an arbitrary
  post anywhere on the site, *Random creator* opens an arbitrary artist.

**Read a post**
- Title, creator (tap to open their page), publish date, file and video counts.
- Tag chips, the post body, a photo gallery grid, and inline video playback.
- Full-screen swipeable image viewer with a position counter.

**Keep things**
- Favourites and a 120-entry browsing history, both stored locally and keyed by
  `service/user/id` so different creators' posts can never collide.
- A download queue with per-file progress, cancel, retry-failed, and a foreground service
  so transfers survive leaving the screen.
- Resumable downloads (HTTP `Range`), Wi-Fi-only mode, and a user-chosen destination folder
  (SAF tree or an absolute path).

**Adapt**
- Back navigates drawer → Home → quit, and quitting always asks for confirmation first.
- English, 简体中文 and 日本語, following the system or pinned in Settings.
- Optional pinned IP for networks where the site's DNS is poisoned; system DNS and VPN work
  by default.

---

## Build

Requirements: JDK 17+, Android SDK with platform 36 and build-tools, Gradle 8.13.

```bash
# Debug
./gradlew :app:assembleDebug

# Release (signed with the debug key so it installs directly; see "Signing" below)
./gradlew :app:assembleRelease
```

The APK lands in `app/build/outputs/apk/<variant>/`.

`local.properties` must point at your SDK:

```properties
sdk.dir=/path/to/Android/sdk
```

### Signing

`release` currently reuses the `localdebug` signing config so the artifact installs without
extra setup. For distribution, generate your own keystore and point `signingConfigs.release`
at it — the certificate in the shipped APK is the standard Android debug key and must not be
used to publish.

### Tests

```bash
# Renders every screen to docs/screenshots (offline, ~20 s)
./gradlew :app:testDebugUnitTest --tests "com.kemono.viewer.ScreenshotTest"

# Exercises the live kemono.cr API; self-skips when the host is unreachable
./gradlew :app:testDebugUnitTest --tests "com.kemono.viewer.ApiIntegrationTest"

# Pure URL rules: thumbnail host, thumbFor() derivation (offline, instant)
./gradlew :app:testDebugUnitTest --tests "com.kemono.viewer.MediaUrlTest"
```

`ApiIntegrationTest` covers list parsing, tags, search, tag pages, post detail, creator pages,
the platform-filtered search, the creator directory, both random endpoints, and the pagination
ceiling. It asserts that a post's identity really is the `service/user/id` triple and that every
download URL is absolute.

`UiSmokeTest` checks the drawer wiring, that the random actions exist on Home and disappear
elsewhere, that Search really builds the mode switch plus one platform chip per service, that
`CreatorActivity` is declared in the manifest, and that back on Home opens the quit dialog
instead of finishing silently.

`MediaUrlTest` pins the media URL rules: thumbnails must use `img.kemono.cr` and never the
origin, and `Api.thumbFor()` must derive the thumbnail from a URL on any of the four CDN nodes
while dropping the `?f=` query and returning `""` for foreign hosts. Those are the rules whose
absence made every image blank.

33 tests in total (10 live API, 4 URL, 11 screenshot, 8 smoke).

---

## How it works

### Lifecycle safety

Every screen loads from the network, so a result can arrive after the user has already left.
The rules the code follows:

- Paged lists run on `viewLifecycleOwner.lifecycleScope` and the scroll listener is detached in
  `onDestroyView`; the adapter is nulled there too. A page that lands late is dropped instead of
  touching a dead view tree.
- `SearchFragment`, `HomeFragment`, `ExploreFragment`, `SavedFragment`, `HistoryFragment` and
  `DownloadFragment` keep their binding in a nullable `_b` and re-check it after every suspend
  point.
- `DetailActivity` and `SettingsActivity` cancel their job in `onDestroy` and bail out when
  `isFinishing || isDestroyed`.
- Tab switches use `commitAllowingStateLoss` behind an `isStateSaved` guard.
- Starting the download foreground service is wrapped in `runCatching`, because Android 12+
  rejects background starts — that used to be a crash, now it is a toast.

### Data layer

| File | Role |
| :--- | :--- |
| `data/net/Api.kt` | OkHttp client: retries with backoff, 429 handling, optional pinned DNS, friendly error strings. |
| `data/Repository.kt` | Parses the API into `PostCard` / `PostDetail`; owns pagination and media URL construction. |
| `data/Settings.kt` | SharedPreferences for the download folder, Wi-Fi-only, language, pinned IP. |
| `data/store/FavoriteStore.kt`, `HistoryStore.kt` | Local lists, keyed by `service/user/id`. |
| `data/download/` | Foreground download service, task records, resume support. |

Two quirks of the upstream API shape the code:

1. **`Accept: text/css` is mandatory.** Without it the API answers 403 with a note that
   scrapers must send that header. Every request sets it.
2. **`count`/`true_count` are unreliable for `tag` and `q` queries.** Measured on
   `/api/v1/posts?tag=art`, the reported total jumps between 8 and 50000 across adjacent
   offsets. The only trustworthy signal is whether a page came back full, so `hasMore` is
   `items.size >= PAGE_SIZE`.

Pagination also stops at `MAX_OFFSET = 50_000`: `/api/v1/posts?o=60000` answers HTTP 400,
while `o=50000` still works.

3. **`service=` is ignored by `/api/v1/posts`.** `?q=miko`, `?q=miko&service=fanbox` and
   `?service=dlsite` all return byte-identical payloads. The platform filter therefore runs on
   the page that just arrived; because a filtered page can be empty while more pages exist, the
   list keeps paging (up to eight empty pages) until something matches.
4. **`/api/v1/creators` has no server-side search.** It always answers with the whole
   ~3.4 MB gzipped directory (108,063 entries), so `Repository.creators()` downloads it once
   through the long-read client, caches it for 30 minutes, and filters locally — the same
   thing the official web UI does.

Random discovery uses the dedicated `GET /api/v1/posts/random` and `GET /api/v1/artists/random`
endpoints, which return a `{service, artist_id, post_id}` triple, rather than picking a random
offset in the feed.

### Media URLs

The detail endpoint reports a `server` per attachment (`https://n3.kemono.cr` and friends),
so file URLs are built as `{server}/data{path}?f={name}` rather than following the redirect
chain from `kemono.cr/data/...`. The `f` parameter is what the site's own front end appends,
and it is what keeps the original file name on download.

Thumbnails go to **`https://img.kemono.cr/thumbnail/data{path}`**, which is exactly what the
site hard-codes (`Ao = "//img.kemono.cr"` in its bundle). Routing them through
`kemono.cr/thumbnail/...` instead looks equivalent — it 302s to the same host — but the origin
sits behind ddos-guard, which lets a browser user agent through and hangs an OkHttp one until
the read timeout. That single difference is why covers and gallery cells stayed blank.

`Api.thumbFor(fullSizeUrl)` derives the thumbnail for any `n1..n4` URL, so the gallery grid and
the fullscreen viewer request the small image first and only then try the original. Some
networks block the `n1..n4` CDN nodes outright while leaving `img.kemono.cr` reachable; in that
situation browsing, covers, the gallery and search all work, full-size images degrade to their
thumbnails, and downloads fail with a message naming the host — a network restriction, not an
app failure.

### Post identity

A numeric post id is only unique inside one creator, so every model carries the
`(service, user, id)` triple and exposes it as `key`. Favourites, history, deduplication and
navigation all use `key`, never the bare id.

### UI

A single `MainActivity` hosts a navigation drawer and swaps fragments. All paged screens
extend `BaseListFragment`, which wires the swipe-refresh layout, the grid adapter and a
`PagedController` that fetches the next page when the list nears its end. `DetailActivity`
renders one post; `ImageViewerActivity` and `VideoPlayerActivity` are the full-screen viewers.

---

## Project layout

```
app/src/main/java/com/kemono/viewer/
├── App.kt                      Application: settings, stores, Coil image loader
├── data/
│   ├── net/Api.kt              HTTP client
│   ├── Repository.kt           API → models
│   ├── Settings.kt             preferences
│   ├── model/Models.kt         PostCard, PostDetail, CreatorItem, …
│   ├── store/                  favourites, history
│   └── download/               foreground download service
└── ui/
    ├── MainActivity.kt         drawer shell
    ├── home/ explore/ search/ saved/ history/ download/
    ├── list/                   tag and category lists
    ├── creator/                creator page
    ├── detail/                 post detail, image viewer, video player
    ├── common/                 BaseListFragment, PagedController
    ├── adapter/                grid + creator adapters
    └── settings/               settings screen
```

---

## Credits

- Site and content: [kemono.cr](https://kemono.cr/).
- UI and feature structure inspired by [Han1meViewer](https://github.com/nsnans/Han1meViewer1),
  reimplemented here in native Android views.
- Built with Kotlin, AndroidX, Material 3, OkHttp, Jsoup and Coil.

## License

Apache License 2.0 — see [LICENSE](LICENSE).
