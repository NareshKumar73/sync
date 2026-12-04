// Shared file preview logic - used by index.html (main browser) and trash.html.
// Requires a modal with ids previewModal/previewTitle/previewBody/previewDownloadBtn.

const AUDIO_PREVIEW_EXTENSIONS = ['mp3', 'wav', 'flac', 'aac', 'm4a', 'opus', 'oga'];

function openPreview(url, name, fileType) {
    document.getElementById('previewTitle').innerText = name;
    document.getElementById('previewDownloadBtn').href = url;
    let body = document.getElementById('previewBody');
    body.innerHTML = ''; // clear

    // Match on the filename's extension - the server's fileType is a MIME subtype
    // ("vnd.microsoft.icon" for .ico, "mpeg" for .mp3, "plain" for .txt), not an extension.
    fileType = name.includes('.') ? name.split('.').pop().toLowerCase() : '';

    if (['jpg', 'jpeg', 'png', 'gif', 'svg', 'webp', 'bmp', 'ico', 'avif'].includes(fileType)) {
        let img = document.createElement('img');
        img.src = url;
        img.style.maxWidth = '100%';
        img.style.maxHeight = '80vh';
        img.style.objectFit = 'contain';
        body.appendChild(img);
    } else if (['mp4', 'webm', 'ogg'].includes(fileType)) {
        let video = document.createElement('video');
        video.src = url;
        video.controls = true;
        video.muted = true; // browsers block unmuted autoplay
        video.autoplay = true;
        video.style.maxWidth = '100%';
        video.style.maxHeight = '80vh';
        body.appendChild(video);
    } else if (AUDIO_PREVIEW_EXTENSIONS.includes(fileType)) {
        // Album art comes from the same server-side thumbnail cache as the grid;
        // only main-browser URLs carry a filecode (trash previews don't), and a
        // file without embedded art 404s - either way the <img> just removes itself.
        // previewBody is a centered flex row - stack art above the player in a column.
        let column = document.createElement('div');
        column.className = 'w-100 p-4';
        body.appendChild(column);
        const filecode = new URL(url, location.href).searchParams.get('filecode');
        if (filecode) {
            let art = document.createElement('img');
            art.src = `/thumbnail?filecode=${encodeURIComponent(filecode)}`;
            art.alt = 'Album art';
            art.className = 'd-block mx-auto mb-3 rounded';
            art.style.maxWidth = '100%';
            art.style.maxHeight = '50vh';
            art.onerror = () => art.remove();
            column.appendChild(art);
        }
        let audio = document.createElement('audio');
        audio.src = url;
        audio.controls = true;
        audio.style.width = '100%';
        column.appendChild(audio);
    } else if (['pdf', 'html'].includes(fileType)) {
        let iframe = document.createElement('iframe');
        iframe.src = url;
        iframe.style.width = '100%';
        iframe.style.height = '80vh';
        iframe.style.border = 'none';
        iframe.style.background = '#fff';
        body.appendChild(iframe);
    } else if (['txt', 'md', 'json', 'log', 'csv', 'xml', 'yml', 'yaml'].includes(fileType)) {
        // Plain-text formats go straight to the paged text viewer - an iframe
        // would load the whole file at once, which hangs on multi-MB logs.
        viewAsText(url);
    } else {
        // Unknown/no extension and any other text-related extension (java, py,
        // js, css, ...) - offer a manual "View as Text" button instead of
        // guessing it's safe to render automatically.
        body.innerHTML = `<div class="p-5 text-center" style="color: var(--md-sys-color-on-surface-variant);">
            <span class="material-symbols-rounded d-block mb-3" style="font-size: 72px;">draft</span>
            <p>Preview not available for ${fileType ? '.' + fileType : 'this'} files.</p>
            <button type="button" class="btn btn-surface btn-sm" onclick="viewAsText('${url}')">
                <span class="material-symbols-rounded">description</span> View as Text
            </button>
        </div>`;
    }

    // "Details" button next to Download, injected once - the footer markup lives
    // in both index.html and trash.html, this keeps them unchanged.
    const params = new URL(url, location.href).searchParams;
    const codeParam = params.has('trashcode') ? 'trashcode' : 'filecode';
    const downloadBtn = document.getElementById('previewDownloadBtn');
    let infoBtn = document.getElementById('previewInfoBtn');
    if (!infoBtn) {
        infoBtn = document.createElement('button');
        infoBtn.type = 'button';
        infoBtn.id = 'previewInfoBtn';
        infoBtn.className = 'btn btn-surface btn-sm px-3';
        infoBtn.innerHTML = '<span class="material-symbols-rounded">info</span> Details';
        downloadBtn.parentElement.insertBefore(infoBtn, downloadBtn);
    }
    infoBtn.onclick = () => {
        bootstrap.Modal.getInstance(document.getElementById('previewModal'))?.hide();
        openInfo(codeParam, params.get(codeParam), name);
    };

    bootstrap.Modal.getOrCreateInstance(document.getElementById('previewModal')).show();
}

// ---------------------------------------------------------------------------
// Details (metadata) modal - built once on first use, shared by index/trash.
// ---------------------------------------------------------------------------
function ensureInfoModal() {
    let modal = document.getElementById('infoModal');
    if (modal) return modal;
    document.body.insertAdjacentHTML('beforeend', `
        <div class="modal fade" id="infoModal" tabindex="-1" aria-labelledby="infoTitle">
            <div class="modal-dialog modal-lg modal-dialog-centered modal-dialog-scrollable">
                <div class="modal-content surface-modal overflow-hidden">
                    <div class="modal-header">
                        <h5 class="modal-title fs-6 fw-semibold text-truncate" id="infoTitle">Details</h5>
                        <button type="button" class="btn-close shadow-none" data-bs-dismiss="modal" aria-label="Close"></button>
                    </div>
                    <div class="modal-body" id="infoBody"></div>
                    <div class="modal-footer py-3">
                        <button type="button" class="btn btn-surface btn-sm px-3" id="infoChecksumBtn">
                            <span class="material-symbols-rounded">tag</span> Compute checksums
                        </button>
                    </div>
                </div>
            </div>
        </div>`);
    return document.getElementById('infoModal');
}

function openInfo(codeParam, code, name) {
    const modal = ensureInfoModal();
    document.getElementById('infoTitle').textContent = name || 'Details';
    const checksumBtn = document.getElementById('infoChecksumBtn');
    const query = `${codeParam}=${encodeURIComponent(code)}`;

    checksumBtn.hidden = true;
    checksumBtn.disabled = false;
    checksumBtn.onclick = async () => {
        checksumBtn.disabled = true;
        checksumBtn.lastChild.textContent = ' Computing…';
        await loadInfo(`/metadata?${query}&checksums=true`);
        checksumBtn.hidden = true;
        checksumBtn.lastChild.textContent = ' Compute checksums';
    };

    bootstrap.Modal.getOrCreateInstance(modal).show();
    loadInfo(`/metadata?${query}`).then(sections => {
        // Folders have no checksums; files already showing them don't need the button.
        checksumBtn.hidden = !sections || 'Folder' in sections || 'Checksums' in sections;
    });
}

async function loadInfo(url) {
    const body = document.getElementById('infoBody');
    if (!body.querySelector('table')) {
        body.innerHTML = '<div class="p-4 text-center"><div class="spinner-border spinner-border-sm text-primary"></div></div>';
    }
    try {
        const res = await fetch(url);
        if (!res.ok) throw new Error('HTTP ' + res.status);
        const sections = await res.json();
        renderInfoSections(body, sections);
        return sections;
    } catch (e) {
        body.innerHTML = '<div class="p-4 text-center text-danger">Failed to load file details.</div>';
        return null;
    }
}

function renderInfoSections(container, sections) {
    container.replaceChildren();
    for (const [title, entries] of Object.entries(sections)) {
        const heading = document.createElement('h6');
        heading.className = 'fw-bold mt-3 mb-2 text-primary';
        heading.textContent = title;

        const table = document.createElement('table');
        table.className = 'table table-sm mb-0';
        // Follow the active theme instead of Bootstrap's white table background.
        table.style.setProperty('--bs-table-bg', 'transparent');
        table.style.setProperty('--bs-table-color', 'inherit');
        for (const [label, value] of Object.entries(entries)) {
            const row = table.insertRow();
            const th = document.createElement('th');
            th.scope = 'row';
            th.textContent = label;
            th.style.width = '35%';
            th.style.fontWeight = '500';
            th.style.color = 'var(--md-sys-color-on-surface-variant)';
            const td = row.insertCell();
            // textContent, never innerHTML - tags/titles come from the file itself (untrusted).
            td.textContent = value;
            td.style.whiteSpace = 'pre-wrap';
            td.style.wordBreak = 'break-word';
            row.prepend(th);
        }
        container.append(heading, table);
    }
    container.firstElementChild?.classList.remove('mt-3');
}

// ---------------------------------------------------------------------------
// Paged text viewer: fetches the file in byte-range chunks instead of all at
// once, so multi-GB logs and single-line minified files can't hang the tab.
// ---------------------------------------------------------------------------
const TEXT_CHUNK_BYTES = 64 * 1024;
const TEXT_LOAD_ALL_LIMIT = 5 * 1024 * 1024;
const TEXT_MAX_LINE_CHARS = 1000;

function formatPreviewBytes(bytes) {
    if (bytes < 1024) return bytes + ' B';
    const units = ['KB', 'MB', 'GB', 'TB'];
    let i = -1;
    do { bytes /= 1024; i++; } while (bytes >= 1024 && i < units.length - 1);
    return bytes.toFixed(1) + ' ' + units[i];
}

function viewAsText(url) {
    const body = document.getElementById('previewBody');
    // Wrapped in a full-width column - previewBody itself is a centered flex row.
    body.innerHTML = `<div class="w-100 align-self-stretch d-flex flex-column">
        <div class="d-flex flex-wrap gap-2 justify-content-end p-2 text-start">
            <button type="button" class="btn btn-surface btn-sm" data-role="fulllines" hidden></button>
            <button type="button" class="btn btn-surface btn-sm" data-role="wrap"></button>
        </div>
        <pre class="p-3 text-start m-0" style="max-height: 70vh; width: 100%; overflow: auto;"></pre>
        <div class="d-flex flex-wrap gap-2 align-items-center justify-content-between p-2 small" data-role="footer"
             style="color: var(--md-sys-color-on-surface-variant);">
            <span data-role="status"></span>
            <span class="d-flex gap-2">
                <button type="button" class="btn btn-surface btn-sm" data-role="more" hidden>Load more</button>
                <button type="button" class="btn btn-surface btn-sm" data-role="all" hidden>Load all</button>
            </span>
        </div>
    </div>`;

    const q = role => body.querySelector(`[data-role="${role}"]`);
    const state = {
        url,
        offset: 0,          // bytes fetched so far
        total: null,        // file size, from Content-Range
        done: false,
        loading: false,
        text: '',
        decoder: new TextDecoder(), // shared across chunks so multi-byte chars split at a boundary decode correctly
        wrap: true,
        showFullLines: false,
        truncatedLines: 0,
        pre: body.querySelector('pre'),
        el: { fullLines: q('fulllines'), wrap: q('wrap'), status: q('status'), more: q('more'), all: q('all') }
    };

    state.el.wrap.onclick = () => { state.wrap = !state.wrap; renderText(state); };
    state.el.fullLines.onclick = () => { state.showFullLines = !state.showFullLines; renderText(state); };
    state.el.more.onclick = () => loadTextChunk(state, TEXT_CHUNK_BYTES);
    state.el.all.onclick = () => loadTextChunk(state, state.total - state.offset);

    state.pre.textContent = 'Loading…';
    loadTextChunk(state, TEXT_CHUNK_BYTES);
}

async function loadTextChunk(state, byteCount) {
    if (state.loading || state.done) return;
    state.loading = true;
    state.el.more.disabled = state.el.all.disabled = true;
    try {
        const end = state.offset + byteCount - 1;
        const res = await fetch(state.url, { headers: { Range: `bytes=${state.offset}-${end}` } });

        let bytes;
        if (res.status === 416) {
            // Range starts at/after EOF - only happens for an empty file.
            bytes = new Uint8Array(0);
            state.total = state.offset;
        } else if (res.status === 206) {
            const m = (res.headers.get('Content-Range') || '').match(/\/(\d+)$/);
            if (m) state.total = Number(m[1]);
            bytes = new Uint8Array(await res.arrayBuffer());
        } else if (res.ok) {
            // Server ignored Range and is sending the whole file: read only the
            // first chunk and cancel the rest. Paging isn't possible, so stop here.
            bytes = await readFirstBytes(res, TEXT_CHUNK_BYTES);
            state.total = Number(res.headers.get('Content-Length')) || null;
            state.offset = 0;
            state.done = true;
        } else {
            throw new Error('HTTP ' + res.status);
        }

        state.offset += bytes.length;
        if (state.total === null || state.offset >= state.total) state.done = true;
        state.text += state.decoder.decode(bytes, { stream: !state.done });
        renderText(state);
    } catch (e) {
        if (!state.pre.isConnected) return;
        if (state.offset === 0) {
            document.getElementById('previewBody').innerHTML =
                '<div class="p-5 text-center text-danger">Failed to load file as text.</div>';
            return;
        }
        state.el.status.textContent = 'Failed to load the next chunk - try again.';
    } finally {
        state.loading = false;
        state.el.more.disabled = state.el.all.disabled = false;
    }
}

async function readFirstBytes(res, max) {
    const reader = res.body.getReader();
    const out = new Uint8Array(max);
    let n = 0;
    while (n < max) {
        const { done, value } = await reader.read();
        if (done) break;
        const take = Math.min(value.length, max - n);
        out.set(value.subarray(0, take), n);
        n += take;
    }
    reader.cancel();
    return out.subarray(0, n);
}

function renderText(state) {
    if (!state.pre.isConnected) return; // modal moved on to another file

    // Very long lines (minified JS/JSON) are cut so a single line can't
    // dominate the view; the toolbar toggle shows them in full.
    state.truncatedLines = 0;
    let shown = state.text;
    if (!state.showFullLines) {
        shown = state.text.split('\n').map(line => {
            if (line.length <= TEXT_MAX_LINE_CHARS) return line;
            state.truncatedLines++;
            return line.slice(0, TEXT_MAX_LINE_CHARS) + ` … [+${(line.length - TEXT_MAX_LINE_CHARS).toLocaleString()} chars]`;
        }).join('\n');
    }
    state.pre.textContent = shown; // textContent, never innerHTML - file content is untrusted
    state.pre.style.whiteSpace = state.wrap ? 'pre-wrap' : 'pre';
    state.pre.style.wordBreak = state.wrap ? 'break-word' : 'normal';

    const { el } = state;
    el.wrap.textContent = state.wrap ? 'No wrap' : 'Wrap lines';
    el.fullLines.hidden = !state.showFullLines && state.truncatedLines === 0;
    el.fullLines.textContent = state.showFullLines
        ? 'Truncate long lines'
        : `Show full lines (${state.truncatedLines} truncated)`;

    el.status.textContent = state.total === null
        ? `Showing first ${formatPreviewBytes(state.offset)}`
        : `Showing ${formatPreviewBytes(state.offset)} of ${formatPreviewBytes(state.total)}`;
    el.more.hidden = state.done;
    el.all.hidden = state.done || state.total === null || state.total - state.offset > TEXT_LOAD_ALL_LIMIT;
}
