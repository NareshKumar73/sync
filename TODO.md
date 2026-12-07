# TODO

Full-stack reassessment (2026-11-26): backend feature ideas from the previous
pass, plus a fresh frontend audit (`code.js`, `index.html`, `history.html`,
`design.css`). Sorted into three buckets: backend work that's ready to start,
frontend work that's ready to start, and frontend work that can't start until
a backend item above it exists. Nothing in this file is implemented yet.

## Ready now — Backend

1. ~~**Delete and rename/move files or folders.**~~ **Fixed:** `FileController`
   now has `DELETE /files` + `PUT /files/rename` (by filecode) and
   `DELETE /folder` + `PUT /folder/rename` (by relative path, matching
   `/zip-folder`'s existing convention for folder-level operations) — all
   reusing the `resolved.normalize().startsWith(appDir)` guard. Delete moves
   to trash rather than hard-deleting (see #4).
2. ~~**Create-folder endpoint.**~~ **Fixed:** `POST /folder?relativePath=...`.
3. ~~**Broadcast a "file list changed" event on the existing STOMP broker**~~ —
   **Fixed:** `FileController` and `SyncService` both inject
   `SimpMessagingTemplate` and send a plain `"changed"` payload to
   `/topic/files` after upload, chunked-upload completion, the new
   delete/rename/create-folder endpoints, and once per `triggerSync()` run
   (not per file, to avoid flooding the topic during a big sync).
4. ~~**Trash instead of hard delete**~~ — **Fixed:** `FileService.moveToTrash()`
   moves the file/folder into `data/.trash` (preserving its relative path,
   `Files.move` handles a whole directory tree in one call) instead of
   deleting; used by both the file and folder delete endpoints.
5. **Optional shared secret between sync nodes.** Still open — you had no
   preference when asked, so going with the smaller default (skip): nodes
   still trust each other by IP:port only. `/api/nodes` accepts any peer
   with zero authentication; revisit if this ever needs to run on something
   less trusted than a LAN.
6. ~~**Remove dead config**~~ — **Fixed:** removed `upd.port=11111` from
   `application.properties`.

Verified live against a running instance: created/renamed/deleted both a
file and a folder, confirmed deletes land in `data/.trash` with the right
relative path, confirmed both path-traversal guards (`../evil` on create,
`../../evil.txt` on rename) and the can't-delete-the-shared-root guard all
return 400, and connected a real STOMP/SockJS client to `/topic/files` to
confirm the broadcast fires with payload `"changed"` after a create-folder
call.

## Ready now — Frontend: bugs & security (do first)

7. ~~**Stored/live XSS via chat**~~ — `code.js:1163,1165,1167`. **Fixed:**
   `avatarUrl`, `displayName`, and `chat.message` now go through the
   existing `escapeHtml()` helper before being interpolated into `innerHTML`.
8. ~~**XSS via a peer's file list in global search**~~ — `code.js:207-217`.
   **Fixed:** `result.node.ipAddress` and `f.relativePath || f.name` are
   escaped; `f.url` is only used if it's a same-origin relative path
   (`startsWith('/')`), so a malicious peer can't supply a `javascript:` URI
   as the download link.
9. ~~**XSS via a peer's data in sync conflicts**~~ — `code.js:709-719`.
   **Fixed:** `meta.name`, `path`, and `meta.size` now go through
   `escapeHtml()`.
10. ~~**Local node table unescaped**~~ — `code.js:523-534`. **Fixed:**
    `node.ipAddress` now goes through `escapeHtml()` in both places it's
    rendered.
11. ~~**Resumable download buffers the whole file in RAM**~~ —
    `code.js:864-1041`. **Fixed:** when the browser supports the File System
    Access API (`showSaveFilePicker`), each chunk is written straight to the
    picked file via a `FileSystemWritableFileStream` instead of being
    collected in `downloadState.chunks[]`; that array now only exists as the
    fallback for browsers without the API, matching prior behavior exactly
    there. `cancelDownload()` aborts the writable too. Verified with a
    harness that loads the real function and mocks `showSaveFilePicker`/
    `fetch`: a simulated 17MB download writes 4 chunks (5+5+5+2MB) straight
    through with `chunks[]` staying empty throughout, closes the stream on
    completion, and `cancelDownload()` aborts it mid-transfer.
12. ~~**`filterFiles()` can throw and abort mid-search**~~ — `code.js:162`.
    **Fixed:** added the same `|| ''` guard `assignFileIconClasses()` already
    has.
13. ~~**Preview video doesn't autoplay**~~ — `code.js:339`. **Fixed:** added
    `video.muted = true` before `video.autoplay = true`.
14. ~~**Chat avatars need outbound internet**~~ — `code.js:1153`. **Fixed:**
    default avatars are now generated locally (an inline SVG data URI with
    the sender's initial on a color derived from their name) instead of
    calling `api.dicebear.com`.
15. ~~**`filterByType(type)` reads the implicit global `event`**~~ —
    `code.js:73`. **Fixed:** now takes `event` as a parameter; the 6 `onclick`
    handlers in `index.html` pass it explicitly.

## Ready now — Frontend: accessibility

16. ~~**9 of 10 modal close buttons have no `aria-label`**~~ —
    `index.html:274,321,352,370,401,468,506,546,567,603`. **Fixed:** all 11
    (counting the QR modal that already had one) now have
    `aria-label="Close"`.
17. ~~**Per-file selection checkboxes have no accessible name**~~ —
    `index.html:211`. **Fixed:** added `th:aria-label="${'Select ' + file.name}"`.
18. ~~**Icon-only file-action buttons rely on `title` only**~~ —
    `index.html:230-245`. **Fixed:** added a matching `aria-label` to each
    (preview/resumable-download/direct-download/folder-zip).
19. ~~**Labels never associated to inputs via `for`/`id`**~~ — e.g.
    `index.html:325,472,514,518,571,579`. **Fixed:** added `for="<id>"` to
    each (also caught one more of the same bug at `:575`, `bgImageFile`,
    not in the original list).

Verified live: loaded the real rendered page and checked every close button,
file checkbox, and action button has an `aria-label`, and every listed
`<label>` now resolves via `document.querySelector('label[for="..."]')`. No
console errors from the new `th:aria-label` Thymeleaf attribute.

## Ready now — Frontend: quality/maintainability

20. ~~**No `response.ok` check or `try/catch` on ~12 fetches**~~ —
    `loadNodes`, `addNode`, `deleteNode`, `testNode`, `loadConflicts`,
    `loadChats`, `sendChatMessage`, `deleteChat`, `clearAllChats`,
    `loadClipboards`, `sendClipboardItem`, `deleteClipboard`,
    `clearAllClipboards`. **Fixed:** all 12 now check `res.ok` and wrap the
    call in `try/catch`, matching `fetchMetrics`/`updateStorageStrip`'s
    existing pattern — a failed request now shows a toast or logs instead of
    throwing unhandled or silently doing nothing.
21. ~~**Duplicated file-extension arrays**~~ — `code.js:43-47` and `75-79`.
    **Fixed:** both now read from one shared `FILE_EXT_GROUPS` constant.
22. ~~**Duplicated clipboard-copy-with-fallback logic**~~ — `copyCurrentUrl`
    vs `copyToClipboard`. **Fixed:** `copyCurrentUrl` now just calls
    `copyToClipboard(null, text, message)`; `copyToClipboard` falls back to
    a toast when no button is given instead of touching `btn.innerHTML`.
23. ~~**O(n²) `innerHTML +=` in render loops**~~ — `loadNodes`,
    `loadConflicts`, `loadClipboards`, chat rendering. **Fixed:** all four
    now build an array via `.map()` and assign `innerHTML` once via
    `.join('')`. `appendChatMessage` (single live message) and
    `renderChatMessages` (bulk) now share one `buildChatHtml()` string
    builder instead of the bulk path calling the single-append path N times.
24. ~~**`CHUNK_SIZE` defined twice**~~ — **Fixed:** removed the local
    redeclaration in `fetchDownloadChunk()`; it now uses the one top-level
    `const` already defined for upload.
25. ~~**Leftover debug `console.log`s**~~ — **Fixed:** removed all three.
26. ~~**Hundreds of repeated inline `style="color: var(--md-sys-color-*)"`**~~
    — **Fixed:** mechanically converted every *pure* single-property
    occurrence (76 in `index.html`, 4 in `history.html`) to the matching
    utility class (`.text-primary`, `.text-danger`, etc.), adding one
    missing class (`.text-tertiary`) to `design.css`. Mixed styles like
    `style="font-size: 18px; color: ...)"` were deliberately left alone —
    the utility classes only cover `color` on its own. The conversion script
    introduced two duplicate `class="..."` attributes (where another
    attribute sat between `class` and the old `style`) — caught and fixed
    both by hand before verifying.
27. ~~**`history.html` duplicates markup instead of using a Thymeleaf
    fragment**~~ — **Fixed:** the transfer-type badge block is now a
    `th:fragment="typeBadge"` referenced via `th:insert="~{::typeBadge}"`
    from the Raw tab. Left as a **parameterless** fragment on purpose: a
    parameterized version (`typeBadge(history)`, called as
    `~{::typeBadge(${history})}`) parsed and ran, but the call-site's
    `history` argument silently didn't bind the way the fragment body
    expected, breaking `history.type` lookups inside it — easy to not notice
    since Thymeleaf only throws once that line is reached. Parameterless
    works because both tables already bind their own `history` loop
    variable via `th:each`, so the fragment just shares that context
    directly; verified by fetching `/history` and checking the response
    wasn't truncated (an in-template exception mid-stream shows up as the
    client seeing an incomplete response, not a clean 500). The surrounding
    `<tr>` row structure itself was left duplicated — the Raw table has one
    extra column (the delete action), and a shared row fragment would need
    a parameter just for that, which didn't seem worth it for one column.
28. **Dead CSS — partially fixed, one audit claim was wrong.**
    `.theme-chip`/`.theme-dot` and `.ripple`/`.mobile-overflow` were
    genuinely dead (zero references anywhere, confirmed by grep) and are
    now deleted. **The `.file-icon.*-icon` background-tint classes are NOT
    dead** — checked the live computed style and the background renders
    exactly as designed (`#FFF3D6` for folders, matching
    `--file-color-folder-bg`); the earlier audit's claim here was incorrect.
    No change needed there.
29. ~~**Two different timezone-picker widgets for the same feature**~~ —
    **Fixed:** `history.html` now uses the same chip-picker UI as
    `index.html` (copied the markup, plus local `selectTimezone()`/
    `updateTzLiveClock()` functions calling `history.html`'s own
    `formatHistoryDates()` instead of `index.html`'s `formatDates()` —
    kept duplicated rather than shared, matching `history.html`'s existing
    pattern of being fully self-contained with its own copy of `showToast`
    etc., not pulling in `code.js`).

Verified live end-to-end after a full server restart (not just unit-level):
reloaded both pages, exercised the search/filter/icon-color/delete-button
rendering on `index.html`, fetched `/history` directly and confirmed the
response completes without truncation, opened the new timezone picker there
and confirmed clicking a chip updates the zone label, `localStorage`, and
the visible dates — matching `index.html`'s behavior exactly.

## Frontend work, now unblocked (backend #1-3 are done)

30. ~~**Delete/rename UI**~~ — **Fixed:** each file/folder row gets a Rename
    and a Delete action button. Rename uses `prompt()` (same native-dialog
    convention this app already uses for clear-history confirmations);
    Delete uses `confirm()` and warns it moves to trash. Both call the
    matching file- or folder-level endpoint based on the row's
    `data-is-dir`, then reload.
31. ~~**Create-folder UI**~~ — **Fixed:** a "New Folder" button next to
    Upload, `prompt()`s for a name, creates it under whatever directory
    you're currently browsing (read from the `path` query param), then
    reloads.
32. ~~**Live file-list auto-refresh**~~ — **Fixed:** `connectWebSocket()` is
    now called unconditionally on page load (previously only when the chat
    modal opened) and also subscribes to `/topic/files`. On a change, it
    auto-reloads after a short toast - *unless* a modal is currently open
    (`document.body` has Bootstrap's `modal-open` class), in which case it
    only shows a toast. That guard matters: the upload and download modals
    stay open for the whole transfer, so without it a multi-file upload in
    one browser tab would get its own page reloaded out from under it by
    its own first file's completion broadcast, aborting the rest of the
    queue.

Verified live against a running instance (not just unit-level): created a
folder, renamed it, and deleted it through the actual rendered buttons
(native dialogs mocked for automation only, everything else — fetch calls,
DOM, server — real); confirmed the page auto-reloads on its own broadcast
when no modal is open, and confirmed it does *not* reload while a modal
(tested with the upload modal) is open.

## Trash browser (added)

33. **Browse/restore/permanently-delete trash.** `GET /trash`, `PUT
    /trash/restore`, `DELETE /trash`, `DELETE /trash/empty` + `trash.html`.
    Restore defaults to the original relative path; if the original parent
    folder no longer exists, the UI asks whether to recreate it or flatten
    the item straight into the shared root (`flatten` param on
    `/trash/restore`). Delete/restore/empty all confirm in the UI first.
34. **Preview in trash + preview fixes.** `GET /trash/preview?trashcode=...`
    streams a trashed file inline for the same preview modal the main
    browser uses (`static/js/preview.js`, now shared between `index.html`
    and `trash.html` instead of duplicated). Fixed: SVG wasn't previewing
    as an image because Spring's `MediaTypeFactory` reports it as subtype
    `svg+xml`, not `svg` - added. Added: audio preview (mp3/wav/flac/aac),
    and a "View as Text" button for any extension not otherwise handled
    (unknown extension, no extension, or any other text-ish format like
    csv/log/xml/yml/py/js/...) that fetches the file and renders it as
    plain text via `textContent` (never `innerHTML`, since file content is
    untrusted).

## Grid (thumbnail) view (added)

35. **List/grid toggle + real cached thumbnails.** A view-toggle button pair
    next to "Sort by:" (`localStorage`-persisted, like the theme picker)
    switches `index.html` between the existing row list and a new
    `.file-grid` card grid, both rendered from the same `${local.files}`
    Thymeleaf loop (same dual-render-and-toggle-visibility pattern
    `history.html` already uses for Consolidated/Raw). Search, sort, and the
    type filter chips were broadened from `.file-item` to
    `.file-item, .grid-card` so they keep working regardless of which view
    is active.
36. **`ThumbnailService` + `GET /thumbnail?filecode=...`.** Real
    server-generated, disk-cached thumbnails (`data/thumbnails/<code>.jpg`),
    not just a CSS-shrunk original - cheap even for a huge source file.
    Images via `thumbnailator` (pure Java, wraps `ImageIO`). Video via a
    shelled-out `ffmpeg` frame grab (`-ss 1s -frames:v 1`), detected once at
    startup and degrading gracefully (plain icon, no error) if `ffmpeg`
    isn't on `PATH`; Alpine's Dockerfile now installs it
    (`apk add ffmpeg`). SVG is served as-is instead of rasterized (already
    small/vector). Cache invalidates by comparing the cached file's mtime
    against the source's.
    Two real Thumbnailator/ffmpeg pitfalls hit and fixed during testing:
    both `Thumbnails.toFile()` and ffmpeg's `image2` muxer infer the output
    format from the *temp* filename's extension, so writing to
    `<code>.jpg.tmp` silently produced `<code>.jpg.tmp.jpg` (Thumbnailator)
    or nothing at all (ffmpeg) instead of the expected path - fixed by
    prefixing the temp name (`tmp-<code>.jpg`) instead of suffixing it, so
    it still ends in `.jpg`. Also hardened `FileService.createFolder()`
    (exists-check + `createDirectory`) to just call `createDirectories`
    (idempotent) - concurrent thumbnail requests racing to create
    `data/thumbnails` on first use were intermittently hitting
    `FileAlreadyExistsException`.
    Grid cards without a real thumbnail: folders get the folder icon; a
    fixed whitelist of plain-text extensions (narrower than the existing
    `FILE_EXT_GROUPS.document`, since pdf/doc/xls/ppt aren't raw text) get
    a lazy-loaded (`IntersectionObserver`) content snippet fetched via a
    `Range: bytes=0-400` request against the file's existing download URL;
    everything else gets a generic icon rather than guessing it's safe to
    show raw bytes as text.

Verified live end-to-end with dummy files (never against the real shared
folder) in an isolated `data/` directory: real image thumbnail (actual
downscaled JPEG, not the icon fallback), real video thumbnail (an actual
extracted frame with a play-icon overlay) with the Preview button still
opening the real interactive `<video>` player unchanged, SVG passthrough,
a text snippet showing real file content, and the generic icon for an
unrecognized extension and for a no-extension file. Confirmed search
filtering and sort-by-size both work identically in grid view as in list
view, and switching views mid-filter preserves the filter.

## Preview: paged text, music, album art (added)

37. **Paged "View as Text".** `viewAsText()` in `preview.js` fetches 64 KB
    `Range` chunks (Load more / Load all under 5 MB) instead of the whole
    file, using the existing Range support on `/download` and Spring's
    automatic Range handling on `/trash/preview`. One `TextDecoder` with
    `stream: true` spans chunks so multi-byte characters split at a boundary
    aren't mangled. Lines over 1,000 chars (minified files) are truncated
    with a "Show full lines" toggle, plus a wrap/no-wrap toggle. If a server
    ignores Range, it reads only the first chunk and cancels the stream.
    txt/md/json/log/csv/xml/yml now open straight in this viewer instead of
    an iframe (which loaded the whole file at once).
38. **Preview matched on MIME subtype, not extension** - `.ico`
    (`vnd.microsoft.icon`), `.mp3` (`mpeg`), `.txt` (`plain`) never matched
    their lists, so ico/music previews showed "not available". Now matches on
    the filename's extension. Added m4a/opus/oga audio. Also: ImageIO can't
    read ico/webp/avif, so `ThumbnailService` serves the original for those.
39. **Album art.** `ThumbnailService` extracts embedded cover art for audio
    via ffmpeg (`-an`, no seek - the cover is a single frame at t=0); shown
    above the player in the preview and as the grid thumbnail. Files where
    ffmpeg produces nothing (no art) are remembered per code+mtime in memory
    so grid renders don't re-spawn ffmpeg. No album art in the trash preview
    (`/thumbnail` only resolves live filecodes).

Verified live with dummy files: 2 MB log paged 64 KB → 128 KB → all;
single-line 290 KB minified file truncated with the toggle working; UTF-8
emoji/CJK file loaded across chunks with zero U+FFFD; empty file; mp3 with
and without cover art in preview and grid (no-art returns 404 twice, cached);
`/trash/preview` returns 206 with `Content-Range`.

## File details / metadata panel (added)

40. **`MetadataService` + `GET /metadata?filecode=...|trashcode=...[&checksums=true]`.**
    Returns ordered sections of label -> value (`File`, `Folder`, `Image`,
    `Camera`, `Location`, `Video`/`Audio`, `Tags`, `PDF`, `Document`,
    `Archive`, `Text`, `Checksums`); the UI renders whatever comes back, so a
    new type is a server-only change. Every file gets basic info plus a
    magic-byte "Detected type" that flags extension mismatches (a PNG named
    `.dat`). Images/EXIF/GPS via `metadata-extractor`; audio/video via
    `ffprobe` JSON (ships with ffmpeg); PDF via OpenPDF in lazy
    (`RandomAccessFileOrArray`) mode; docx/xlsx/pptx by reading
    `docProps/*.xml` from the zip (DOCTYPE disallowed against XXE, entry read
    capped at 1 MB against decompression bombs); zip via the central directory
    only; text via one streaming pass (encoding, line endings, longest line,
    capped at 50M chars). Folder totals stop at 10k entries. SHA-256 + MD5 are
    opt-in (button) and cached per path+size+mtime. Each extractor is isolated
    (`extractSafely`) so a malformed file still shows its basic info.
    Values are rendered with `textContent` - tags/titles come from the file.
    **Known limit:** OpenPDF needs the optional BouncyCastle jars (~8 MB, not
    bundled) to open *any* encrypted PDF, even owner-password-only ones, so
    those show only "Encrypted: Yes - details not readable". Caught as
    `NoClassDefFoundError` (an `Error`, not an `Exception`), which is why
    `extractSafely` also catches `LinkageError`.
41. **Folders now get a `code`** in `FileService.buildFileMeta` (was files
    only), so the Details panel can look them up; folder download/delete/
    rename still go by relativePath. Also fixed `deleteItem`/`renameItem`
    in `code.js` using `.closest('.file-item')`, which is null on grid cards
    - the grid view's Delete button threw instead of deleting.

Verified live with dummy files only: EXIF JPEG (camera, exposure, GPS),
tagged mp4 and mp3 (codecs, duration, album art, tags), 3-page PDF with info
dict, encrypted PDF (graceful), docx properties, zip (entries, ratio,
comment), CRLF/mixed/Latin-1 text, PNG disguised as `.dat`, binary with no
extension, folder totals, checksums matching `Get-FileHash`, Details from
list rows, the preview modal and trash, grid Delete.

## Dialogs, toast escaping, path-safety tests (added)

42. **In-app dialogs instead of `confirm()`/`prompt()`.** `static/js/dialog.js`
    (`appDialog`/`confirmDialog`/`promptDialog`, Promise-based, one reusable
    Bootstrap modal) replaces all 14 native dialogs on the files, trash and
    history pages; every confirmation was kept. Rename validates inline and
    pre-selects the name without its extension; destructive dialogs focus
    Cancel; trash restore with a missing original folder is one dialog with
    explicit choices. Stacks over an open modal (chat) via `design.css`
    z-index rules. Grid cards also got the Rename button.
43. **Toasts on `trash.html`/`history.html` rendered their message as HTML** -
    a file name with markup would run in the "Restored ..." toast (possible
    on Linux/Docker, where `<`/`>` are legal in file names). `showToast` now
    appends the message as a text node.
44. **Path-safety tests.** `FileControllerWebMvcTest` hadn't been able to
    start since `ThumbnailService`/`MetadataService` were added to
    `FileController` (missing `@MockitoBean`s), so none of its tests ran -
    fixed. New coverage: every folder endpoint, `/zip-folder` (targets made to
    exist, so only the containment check can reject them), chunked and plain
    upload (target folder, filename, uuid), the shared root itself, and the
    filecode/trashcode boundary (a real but unindexed file can't be acted on
    by name), each asserting both the status and that nothing on disk
    changed; `FileService.move`/`listDirectory`/`listTrash` and sync file
    downloads for parent hops, absolute paths, and a sibling named
    `shared-evil` (catches a `String.startsWith` regression). Checked by
    temporarily weakening three guards: each one failed exactly its test.

## Bulk delete/move, no-overwrite move, bad-name 400 (added)

45. **Bulk delete and move.** `POST /files/bulk-delete` and
    `POST /files/bulk-move` take `{filecodes, destination}` (JSON,
    `dto/BulkFileRequest`), apply per item with the same filecode boundary
    and appDir containment as the single-item endpoints, and return
    `{done, failed:[{name, reason}]}` - 200, or 207 if anything failed;
    one `refreshFileList` + one broadcast per request. Folder rows now have a
    selection checkbox too, and the selection bar gained Move and Delete.
    Grid cards got checkboxes as well (#48). Move shows a destination
    dropdown (`/files/recursive` folders, minus the current folder and the
    selected folders' own subtrees), then a confirmation listing the items;
    Delete confirms with the same list. Partial failures show in a dialog,
    and `bulkInProgress` stops the `/topic/files` auto-reload from wiping
    that result before it's read. The multi-file ZIP still packs files only
    and now says so when folders are selected. `dialog.js` gained `choices`
    (dropdown) and `cancelText: null`.
46. **`FileService.move` no longer overwrites.** It used `REPLACE_EXISTING`,
    so renaming `a.txt` to an existing `b.txt` permanently destroyed `b.txt`
    (bypassing the trash). Now a clash throws `FileAlreadyExistsException` ->
    409 from both rename endpoints, "already exists there" per item in bulk
    move; moving a folder into its own subtree is refused too.
    A case-only rename on Windows (`a.txt` -> `A.txt`) used to return 200 and
    do nothing (`Files.move` treats it as the same file); `move` now goes
    through a temporary name for that case, rolling back if the second step
    fails.
47. **`InvalidPathException` -> 400** in `GlobalExceptionHandler`: names the
    OS can't represent (Windows trailing space or `:`, NUL anywhere) were
    500s. A probe of 25 Windows/encoding tricks found no escape from appDir:
    `\\server`, `\\?\`, `C:evil` and root-relative paths are rejected or stay
    inside; `...`/trailing-dot/device names (`CON`, `NUL`) stay inside
    (`NUL` silently discards an upload); query params are URL-decoded once
    before the guard sees them.

Verified live with dummy files only: moved 3 files + a folder (with a
subfolder) into `docs/` where a same-named file already existed - 3 moved,
the clash reported and both copies untouched; moved back with one clash -
failure dialog stayed up with no auto-reload; bulk-deleted a folder + file
into the trash; rename clash -> 409; trailing-space and `:` names -> 400.

48. **Selection in grid view.** Each grid card has a checkbox (`.grid-check`,
    no form name) that only mirrors the list's `.file-check` box for the same
    filecode - the list boxes stay the single source of truth, so Select All,
    the ZIP form, Move and Delete work unchanged and nothing is submitted
    twice. Selected cards get a primary-colored outline; once anything is
    selected every card's checkbox stays visible. The checkbox sits at the
    thumbnail's bottom-left because a file card's five top-right action
    buttons span nearly the whole 176px card. Card controls (checkbox and
    action buttons, which were hover-only) now also show on keyboard focus
    and always on touch screens (`@media (hover: none)`). `updateSelection()`
    also runs on load (checkboxes restored by back/forward) and no longer
    throws in an empty folder, which has no Select All box.

Verified live with dummy files: ticked two files and a folder from the grid
with real clicks (list boxes, count and outlines all in sync), moved them to
another folder through the bar, Select All ticks every card, keyboard focus
and the phone emulation show the controls, empty folder loads clean.
49. **Download ZIP includes selected folders.** `ZipStreamService.writeZip`
    packs a selected folder as `name/...` (empty subfolders included) instead
    of skipping it; the folder walk moved to `ZipStreamService.addFolder`,
    now shared with `/zip-folder`. Replaces #45's "folders are skipped"
    notice. Covered by `ZipStreamServiceTest`; both downloads checked live.

## Backlog - not started

- **Edit a file as text, from the browser.** Requested, for later - not
  implemented yet. Would need a write-side counterpart to `/trash/preview`'s
  text path (an endpoint that overwrites a file's bytes from submitted
  text) plus an editable `<textarea>`/edit mode in the preview modal's
  "View as Text" path, with the usual appDir-containment check before any
  write.

## No action needed, flagged only for awareness

- `FileService.listDirectory`/`listDirectoryRecursive` return the whole
  directory in one JSON response with no pagination. Fine at current scale;
  revisit only for a shared folder with tens of thousands of files in one
  directory.
- Security in the templates themselves is clean: no `th:utext` anywhere in
  `index.html`/`history.html` — every dynamic value goes through
  auto-escaping `th:text`. The XSS issues above (#7-10) are all in
  `code.js`'s own `innerHTML` building, not the Thymeleaf templates.
