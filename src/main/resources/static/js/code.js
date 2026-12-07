// ===================================================================
// SYNC-KING — Material You Expressive JavaScript
// ===================================================================

// Shared file-extension groupings (used for both icon assignment and the type filter chips)
const FILE_EXT_GROUPS = {
    image: ['jpg','jpeg','png','gif','svg','webp','bmp','ico'],
    video: ['mp4','webm','ogg','avi','mkv','mov','flv'],
    document: ['pdf','doc','docx','txt','md','html','json','xml','csv','xls','xlsx','ppt','pptx'],
    archive: ['zip','rar','7z','tar','gz','bz2'],
    audio: ['mp3','wav','ogg','flac','aac','m4a','wma','opus','oga']
};

// Grid view only: plain-text-ish extensions worth auto-rendering a content
// snippet for. Narrower than FILE_EXT_GROUPS.document (skips pdf/doc/xls/ppt,
// which aren't readable as raw text) - unlisted/unknown extensions just get
// the generic icon in the grid instead of showing raw bytes as "text".
const TEXT_SNIPPET_EXTENSIONS = ['txt','md','log','csv','json','xml','yml','yaml','ini','conf','properties','java','js','ts','py','c','cpp','h','sh','bat','css','sql','gitignore'];

// Toast Notification System (replaces alert())
function showToast(message, duration = 3000) {
    const container = document.getElementById('toastContainer');
    if (!container) return;
    const toast = document.createElement('div');
    toast.className = 'toast-m3';
    toast.innerHTML = `<span class="material-symbols-rounded" style="font-size:20px;">info</span> ${message}`;
    container.appendChild(toast);
    setTimeout(() => {
        toast.style.opacity = '0';
        toast.style.transform = 'translateX(40px)';
        toast.style.transition = 'all 300ms ease';
        setTimeout(() => toast.remove(), 300);
    }, duration);
}

// Global Timezone Formatter
function formatDateByTimezone(epochOrDateString) {
    if (!epochOrDateString) return 'Unknown';
    const tz = localStorage.getItem('fileTimezone') || 'Asia/Kolkata';
    try {
        let options = {
            year: 'numeric', month: 'short', day: 'numeric',
            hour: '2-digit', minute: '2-digit', second: '2-digit', hour12: true
        };
        if (tz !== 'local') {
            options.timeZone = tz;
        }
        const d = new Date(epochOrDateString);
        return new Intl.DateTimeFormat('en-US', options).format(d);
    } catch(e) {
        return new Date(epochOrDateString).toLocaleString();
    }
}

// File Type Icon Assignment
function assignFileIconClasses() {
    const fileItems = document.querySelectorAll('.file-item');

    fileItems.forEach(item => {
        const name = (item.getAttribute('data-name') || '').toLowerCase();
        const isDir = item.getAttribute('data-is-dir') === 'true';
        const iconEl = item.querySelector('.file-icon');
        if (!iconEl) return;

        if (isDir) {
            iconEl.classList.add('folder-icon');
        } else {
            const ext = name.split('.').pop();
            if (FILE_EXT_GROUPS.image.includes(ext)) iconEl.classList.add('image-icon');
            else if (FILE_EXT_GROUPS.video.includes(ext)) iconEl.classList.add('video-icon');
            else if (FILE_EXT_GROUPS.document.includes(ext)) iconEl.classList.add('document-icon');
            else if (FILE_EXT_GROUPS.archive.includes(ext)) iconEl.classList.add('archive-icon');
            else if (FILE_EXT_GROUPS.audio.includes(ext)) iconEl.classList.add('audio-icon');
            else iconEl.classList.add('generic-icon');
        }
    });
}

// Grid (thumbnail) view
function setViewMode(mode) {
    localStorage.setItem('syncViewMode', mode);
    applyViewMode();
}

function applyViewMode() {
    const mode = localStorage.getItem('syncViewMode') || 'list';
    const list = document.getElementById('file-list-container');
    const grid = document.getElementById('file-grid-container');
    const listBtn = document.getElementById('viewListBtn');
    const gridBtn = document.getElementById('viewGridBtn');
    if (!list || !grid) return;

    const showGrid = mode === 'grid';
    list.classList.toggle('d-none', showGrid);
    grid.classList.toggle('d-none', !showGrid);
    if (listBtn) listBtn.classList.toggle('active', !showGrid);
    if (gridBtn) gridBtn.classList.toggle('active', showGrid);
}

// Real <img> pointing at the server-generated/cached thumbnail, falling
// back to a plain icon in its place if generation failed or the file type
// isn't thumbnailable (e.g. ffmpeg unavailable for a video).
function buildThumbImage(code, thumbEl, iconClass, iconName) {
    const img = document.createElement('img');
    img.className = 'grid-thumb-img';
    img.loading = 'lazy';
    img.alt = '';
    img.src = `/thumbnail?filecode=${encodeURIComponent(code)}`;
    img.onerror = () => {
        thumbEl.innerHTML = `<span class="material-symbols-rounded grid-thumb-icon ${iconClass}">${iconName}</span>`;
    };
    return img;
}

function renderGridThumbnails() {
    const cards = document.querySelectorAll('.grid-card');
    const snippetTargets = [];

    cards.forEach(card => {
        const thumb = card.querySelector('.grid-thumb');
        if (!thumb) return;
        const isDir = card.getAttribute('data-is-dir') === 'true';
        const name = (card.getAttribute('data-name') || '').toLowerCase();
        const code = card.getAttribute('data-code');
        const ext = name.includes('.') ? name.split('.').pop() : '';

        if (isDir) {
            thumb.innerHTML = '<span class="material-symbols-rounded grid-thumb-icon folder-icon">folder</span>';
        } else if (FILE_EXT_GROUPS.image.includes(ext)) {
            thumb.appendChild(buildThumbImage(code, thumb, 'image-icon', 'image'));
        } else if (FILE_EXT_GROUPS.video.includes(ext)) {
            thumb.appendChild(buildThumbImage(code, thumb, 'video-icon', 'movie'));
            const play = document.createElement('span');
            play.className = 'material-symbols-rounded grid-play-overlay';
            play.textContent = 'play_circle';
            thumb.appendChild(play);
        } else if (FILE_EXT_GROUPS.audio.includes(ext)) {
            thumb.appendChild(buildThumbImage(code, thumb, 'audio-icon', 'music_note')); // album art, if embedded
        } else if (FILE_EXT_GROUPS.archive.includes(ext)) {
            thumb.innerHTML = '<span class="material-symbols-rounded grid-thumb-icon archive-icon">folder_zip</span>';
        } else if (TEXT_SNIPPET_EXTENSIONS.includes(ext)) {
            thumb.innerHTML = '<pre class="grid-text-snippet"></pre>';
            snippetTargets.push({ el: thumb.querySelector('.grid-text-snippet'), url: card.getAttribute('data-url') });
        } else {
            thumb.innerHTML = '<span class="material-symbols-rounded grid-thumb-icon generic-icon">description</span>';
        }
    });

    observeTextSnippets(snippetTargets);
}

function observeTextSnippets(targets) {
    if (targets.length === 0) return;

    if (!('IntersectionObserver' in window)) {
        targets.forEach(t => loadTextSnippet(t.el, t.url));
        return;
    }

    const observer = new IntersectionObserver((entries, obs) => {
        entries.forEach(entry => {
            if (!entry.isIntersecting) return;
            const target = targets.find(t => t.el === entry.target);
            if (target) loadTextSnippet(target.el, target.url);
            obs.unobserve(entry.target);
        });
    }, { rootMargin: '200px' });

    targets.forEach(t => observer.observe(t.el));
}

async function loadTextSnippet(el, url) {
    if (!url || !el) return;
    try {
        const res = await fetch(url, { headers: { Range: 'bytes=0-400' } });
        if (!res.ok && res.status !== 206) throw new Error('Snippet fetch failed');
        el.textContent = await res.text();
    } catch (e) {
        const thumb = el.closest('.grid-thumb');
        if (thumb) thumb.innerHTML = '<span class="material-symbols-rounded grid-thumb-icon generic-icon">description</span>';
    }
}

// File Type Chip Filter
function filterByType(type, event) {
    // Update chip active states
    document.querySelectorAll('.chip').forEach(c => c.classList.remove('active'));
    event.currentTarget.classList.add('active');
    
    // Targets both the list rows and the grid cards - whichever view is
    // active - so switching views doesn't lose the active filter.
    const items = document.querySelectorAll('.file-item, .grid-card');
    items.forEach(item => {
        const name = (item.getAttribute('data-name') || '').toLowerCase();
        const isDir = item.getAttribute('data-is-dir') === 'true';

        if (type === 'all') {
            item.style.display = '';
            return;
        }

        const ext = name.split('.').pop();
        let match = false;

        if (type === 'image') match = FILE_EXT_GROUPS.image.includes(ext);
        else if (type === 'video') match = FILE_EXT_GROUPS.video.includes(ext);
        else if (type === 'document') match = FILE_EXT_GROUPS.document.includes(ext) || isDir;
        else if (type === 'archive') match = FILE_EXT_GROUPS.archive.includes(ext);
        else if (type === 'audio') match = FILE_EXT_GROUPS.audio.includes(ext);

        item.style.display = match ? '' : 'none';
    });
}

// File/folder create, rename, delete
function invalidNameReason(name) {
    if (!name) return 'Name cannot be empty';
    if (/[\/\\<>"]/.test(name) || name.includes('..')) return 'Name cannot contain / \\ < > " or ..';
}

async function createFolderPrompt() {
    const name = await promptDialog({ title: 'New folder', placeholder: 'Folder name', confirmText: 'Create', validate: invalidNameReason });
    if (!name) return;
    const currentPath = new URLSearchParams(window.location.search).get('path') || '';
    const relativePath = currentPath ? `${currentPath}/${name}` : name;

    fetch(`/folder?relativePath=${encodeURIComponent(relativePath)}`, { method: 'POST' })
        .then(res => {
            if (!res.ok) throw new Error('Create folder failed');
            showToast(`Folder "${escapeHtml(name)}" created`);
            setTimeout(() => window.location.reload(), 800);
        })
        .catch(() => showToast(`Failed to create folder "${escapeHtml(name)}"`));
}

async function deleteItem(btn) {
    const isDir = btn.closest('.file-item, .grid-card').getAttribute('data-is-dir') === 'true';
    const name = btn.getAttribute('data-name');
    if (!await confirmDialog({ title: `Delete ${isDir ? 'folder' : 'file'}`, message: `Delete "${name}"? It will be moved to trash.`, confirmText: 'Delete', danger: true })) return;

    const url = isDir
        ? `/folder?path=${encodeURIComponent(btn.getAttribute('data-path'))}`
        : `/files?filecode=${encodeURIComponent(btn.getAttribute('data-filecode'))}`;

    fetch(url, { method: 'DELETE' })
        .then(res => {
            if (!res.ok) throw new Error('Delete failed');
            showToast(`Deleted "${escapeHtml(name)}"`);
            setTimeout(() => window.location.reload(), 800);
        })
        .catch(() => showToast(`Failed to delete "${escapeHtml(name)}"`));
}

async function renameItem(btn) {
    const isDir = btn.closest('.file-item, .grid-card').getAttribute('data-is-dir') === 'true';
    const oldName = btn.getAttribute('data-name');
    const oldPath = btn.getAttribute('data-path');
    const dot = oldName.lastIndexOf('.');
    const newName = await promptDialog({
        title: `Rename ${isDir ? 'folder' : 'file'}`, value: oldName, confirmText: 'Rename', validate: invalidNameReason,
        selectEnd: !isDir && dot > 0 ? dot : undefined // pre-select the name but not the extension
    });
    if (!newName || newName === oldName) return;
    if (!await confirmDialog({ title: 'Confirm rename', message: `Rename "${oldName}" to "${newName}"?`, confirmText: 'Rename' })) return;

    // Keep it in the same parent folder; swap only the final path segment.
    const parent = oldPath.includes('/') ? oldPath.slice(0, oldPath.lastIndexOf('/') + 1) : '';
    const newPath = parent + newName;

    const url = isDir
        ? `/folder/rename?path=${encodeURIComponent(oldPath)}&newRelativePath=${encodeURIComponent(newPath)}`
        : `/files/rename?filecode=${encodeURIComponent(btn.getAttribute('data-filecode'))}&newRelativePath=${encodeURIComponent(newPath)}`;

    fetch(url, { method: 'PUT' })
        .then(res => {
            if (!res.ok) throw new Error('Rename failed');
            showToast(`Renamed to "${escapeHtml(newName)}"`);
            setTimeout(() => window.location.reload(), 800);
        })
        .catch(() => showToast(`Failed to rename "${escapeHtml(oldName)}"`));
}

// Storage Stats Strip
async function updateStorageStrip() {
    try {
        const res = await fetch('/api/storage/status');
        const storage = await res.json();
        const usedGB = ((storage.used + storage.reserved) / (1024**3)).toFixed(1);
        const limitGB = (storage.limit / (1024**3)).toFixed(0);
        const percent = ((storage.used + storage.reserved) / storage.limit) * 100;
        
        const text = document.getElementById('storageStripText');
        if (text) text.innerText = `${usedGB} GB / ${limitGB} GB`;
        
        const ring = document.getElementById('storageRing');
        if (ring) {
            const circumference = 2 * Math.PI * 15.91549430918954;
            const offset = circumference - (percent / 100) * circumference;
            ring.style.strokeDasharray = circumference;
            ring.style.strokeDashoffset = offset;
        }
    } catch(e) {
        const text = document.getElementById('storageStripText');
        if (text) text.innerText = 'Unavailable';
    }
}

// App Bar Elevation on Scroll + FAB Hide on Scroll
let lastScrollY = 0;
window.addEventListener('scroll', () => {
    // Navbar elevation
    const nav = document.querySelector('.glass-nav');
    if (nav) {
        nav.classList.toggle('elevated', window.scrollY > 10);
    }
    
    // FAB hide on scroll down
    const fab = document.getElementById('uploadFab');
    if (fab) {
        if (window.scrollY > lastScrollY && window.scrollY > 200) {
            fab.style.transform = 'translateY(200px)';
            fab.style.transition = 'transform 300ms cubic-bezier(0.2, 0, 0, 1)';
        } else {
            fab.style.transform = 'translateY(0)';
            fab.style.transition = 'transform 300ms cubic-bezier(0.05, 0.7, 0.1, 1.0)';
        }
    }
    lastScrollY = window.scrollY;
});

// Utility and existing functions
async function filterFiles() {
    const input = document.getElementById('searchInput');
    const scope = document.getElementById('searchScope');
    if(!input) return;
    
    const filter = input.value.toLowerCase();
    
    const items = document.querySelectorAll('.file-item, .grid-card');
    items.forEach(item => {
        const name = (item.getAttribute('data-name') || '').toLowerCase();
        item.style.display = name.includes(filter) ? '' : 'none';
    });
    
    // Handle Global Search
    const globalContainer = document.getElementById('global-search-results');
    const globalResults = document.getElementById('global-search-container');
    
    if (scope && scope.value === 'global' && filter.length >= 2) {
        if (globalContainer) globalContainer.classList.remove('d-none');
        if (globalResults) globalResults.innerHTML = '<div class="text-center p-3"><div class="spinner-border spinner-border-sm text-primary"></div><small class="ms-2 text-secondary">Searching nodes...</small></div>';
        
        try {
            // The peer fan-out now happens server-side (GET /api/search/global)
            // instead of the browser calling each peer directly.
            const res = await fetch(`/api/search/global?query=${encodeURIComponent(filter)}`);
            if (!res.ok) throw new Error('Global search failed');
            const results = await res.json();

            if (results.length === 0) {
                globalResults.innerHTML = '<div class="alert alert-secondary small py-2">No matches found on remote nodes.</div>';
                return;
            }

            let globalHtml = '';
            let totalGlobalFound = 0;

            results.forEach(result => {
                const matchedFiles = result.files || [];
                if (matchedFiles.length > 0) {
                    globalHtml += `<div class="mb-3 p-3 rounded-3" style="background: var(--md-sys-color-surface-container-low); border: 1px solid var(--md-sys-color-outline-variant);">
                        <div class="d-flex justify-content-between mb-2 border-bottom pb-2">
                            <span class="fw-bold" style="color: var(--md-sys-color-on-surface);"><span class="material-symbols-rounded me-2" style="color: var(--md-sys-color-primary); font-size: 18px;">dns</span>Node: ${escapeHtml(result.node.ipAddress)}</span>
                            <a href="http://${escapeHtml(result.node.ipAddress)}:${result.node.port}/" target="_blank" class="badge" style="background: var(--md-sys-color-primary); color: var(--md-sys-color-on-primary); text-decoration: none;">Open Node</a>
                        </div>`;

                    matchedFiles.forEach(f => {
                        let iconName = f.directory ? 'folder' : 'description';
                        let iconColor = f.directory ? 'var(--file-color-folder)' : 'var(--md-sys-color-secondary)';
                        // Only trust a relative, same-origin-style path from the peer; never let its response
                        // control a javascript: URI or similar via f.url.
                        const safeUrl = (typeof f.url === 'string' && f.url.startsWith('/')) ? f.url : '';
                        const downloadLink = safeUrl
                            ? `<a href="http://${escapeHtml(result.node.ipAddress)}:${result.node.port}${escapeHtml(safeUrl)}" class="btn btn-sm py-0" style="color: var(--md-sys-color-primary);" title="Download"><span class="material-symbols-rounded" style="font-size: 18px;">download</span></a>`
                            : '';
                        globalHtml += `<div class="d-flex justify-content-between align-items-center py-1">
                            <span class="small" style="color: var(--md-sys-color-on-surface-variant);"><span class="material-symbols-rounded me-2" style="font-size: 16px; color: ${iconColor};">${iconName}</span>${escapeHtml(f.relativePath || f.name)}</span>
                            ${downloadLink}
                        </div>`;
                        totalGlobalFound++;
                    });
                    globalHtml += `</div>`;
                }
            });
            
            if (totalGlobalFound > 0) {
                globalResults.innerHTML = globalHtml;
            } else {
                globalResults.innerHTML = `<div class="alert alert-secondary small py-2">No matches found on remote nodes.</div>`;
            }
            
        } catch(e) {
            globalResults.innerHTML = '<div class="alert alert-danger small py-2">Error connecting to network nodes.</div>';
        }
    } else {
        if (globalContainer) globalContainer.classList.add('d-none');
    }
}

function sortFiles() {
    const select = document.getElementById('sortSelect');
    if (!select) return;

    const sortBy = select.value;
    localStorage.setItem('fileSortOrder', sortBy);

    sortContainer('file-list-container', 'file-item', sortBy);
    sortContainer('file-grid-container', 'grid-card', sortBy);
}

function sortContainer(containerId, itemClass, sortBy) {
    const outer = document.getElementById(containerId);
    if (!outer) return;
    // The grid container wraps its cards in an inner .file-grid element -
    // appendChild below needs that actual grid parent, not file-grid-container
    // itself, or cards would end up outside the CSS grid.
    const container = outer.querySelector('.file-grid') || outer;

    const items = Array.from(container.getElementsByClassName(itemClass));
    if (items.length === 0) return;

    items.sort((a, b) => {
        const aVal = a.dataset;
        const bVal = b.dataset;

        const aIsDir = aVal.isDir === 'true';
        const bIsDir = bVal.isDir === 'true';

        if (aIsDir !== bIsDir) {
            return aIsDir ? -1 : 1;
        }

        let result = 0;
        switch (sortBy) {
            case 'name':
                result = (aVal.name || '').localeCompare(bVal.name || '');
                break;
            case 'name-desc':
                result = (bVal.name || '').localeCompare(aVal.name || '');
                break;
            case 'date':
                result = (parseInt(bVal.date) || 0) - (parseInt(aVal.date) || 0);
                break;
            case 'date-asc':
                result = (parseInt(aVal.date) || 0) - (parseInt(bVal.date) || 0);
                break;
            case 'size':
                result = (parseInt(bVal.size) || 0) - (parseInt(aVal.size) || 0);
                break;
            case 'size-asc':
                result = (parseInt(aVal.size) || 0) - (parseInt(bVal.size) || 0);
                break;
        }
        return result;
    });

    // Re-append items in sorted order
    items.forEach(item => container.appendChild(item));
}

function toggleAll(source) {
    let checkboxes = document.getElementsByClassName('file-check');
    for (let i = 0; i < checkboxes.length; i++) {
        checkboxes[i].checked = source.checked;
    }
    updateSelection();
}

// Grid checkboxes only mirror the list's .file-check boxes, which stay the single
// source of truth for selection (and the only ones submitted with the ZIP form).
function toggleGridCheck(gridCb) {
    const listCb = document.querySelector(`.file-check[value="${CSS.escape(gridCb.getAttribute('data-code'))}"]`);
    if (listCb) listCb.checked = gridCb.checked;
    updateSelection();
}

function updateSelection() {
    const checked = new Set([...document.querySelectorAll('.file-check:checked')].map(cb => cb.value));
    const count = checked.size;

    document.querySelectorAll('.grid-check').forEach(g => {
        g.checked = checked.has(g.getAttribute('data-code'));
        g.closest('.grid-card').classList.toggle('selected', g.checked);
    });
    document.querySelector('.file-grid')?.classList.toggle('selecting', count > 0);

    document.getElementById('selected-count').innerText = count;
    let selectionBar = document.getElementById('selection-bar');
    
    if (count > 0) {
        selectionBar.classList.add('show');
    } else {
        selectionBar.classList.remove('show');
        const selectAll = document.getElementById('select-all'); // absent in an empty folder
        if (selectAll) selectAll.checked = false;
    }
}

function selectedItems() {
    return [...document.querySelectorAll('.file-check:checked')].map(cb => ({
        code: cb.value,
        name: cb.getAttribute('data-name'),
        path: cb.getAttribute('data-path'),
        isDir: cb.closest('.file-item').getAttribute('data-is-dir') === 'true'
    }));
}

function submitZipDownload() {
    const items = selectedItems();
    // The multi-file ZIP only packs files; each folder row has its own ZIP button.
    if (items.every(i => i.isDir)) {
        showToast('Folders download from their own ZIP button');
        return;
    }
    if (items.some(i => i.isDir)) showToast('Selected folders are skipped - use each folder\'s own ZIP button', 5000);
    document.getElementById('download-form').submit();
}

// "• a\n• b\n…and 3 more" - plain text for the dialog's textContent message.
function describeItems(items, max = 8) {
    const lines = items.slice(0, max).map(i => `• ${i.name}${i.isDir ? '/' : ''}`);
    if (items.length > max) lines.push(`…and ${items.length - max} more`);
    return lines.join('\n');
}

function countLabel(n) {
    return `${n} item${n === 1 ? '' : 's'}`;
}

// While true, the /topic/files listener doesn't auto-reload: runBulk reloads
// itself, after any failures have been shown and read.
let bulkInProgress = false;

async function runBulk(url, body, verb) {
    bulkInProgress = true;
    try {
        const res = await fetch(url, { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(body) });
        const data = await res.json().catch(() => ({}));
        if (!res.ok && res.status !== 207) throw new Error(data.message || `HTTP ${res.status}`);
        if (data.failed.length) {
            await appDialog({
                title: `${verb} ${data.done.length} of ${data.done.length + data.failed.length}`,
                message: `These were not changed:\n\n${data.failed.map(f => `• ${f.name} - ${f.reason}`).join('\n')}`,
                cancelText: null
            });
        } else {
            showToast(`${verb} ${countLabel(data.done.length)}`);
        }
        if (data.done.length) {
            setTimeout(() => window.location.reload(), data.failed.length ? 0 : 1200);
        } else {
            bulkInProgress = false;
        }
    } catch (e) {
        bulkInProgress = false;
        showToast(`${verb === 'Moved' ? 'Move' : 'Delete'} failed: ${escapeHtml(e.message)}`);
    }
}

async function bulkDelete() {
    const items = selectedItems();
    if (!items.length) return;
    if (!await confirmDialog({
        title: `Delete ${countLabel(items.length)}`,
        message: `Move these to trash?\n\n${describeItems(items)}`,
        confirmText: 'Delete', danger: true
    })) return;
    runBulk('/files/bulk-delete', { filecodes: items.map(i => i.code) }, 'Deleted');
}

async function bulkMove() {
    const items = selectedItems();
    if (!items.length) return;
    const current = new URLSearchParams(window.location.search).get('path') || '';

    let folders;
    try {
        const res = await fetch('/files/recursive');
        if (!res.ok) throw new Error();
        folders = (await res.json()).files.filter(f => f.directory).map(f => f.relativePath);
    } catch (e) {
        showToast('Could not load the folder list');
        return;
    }

    // Not the folder they're already in, and not into a selected folder or anything under it.
    const selectedDirs = items.filter(i => i.isDir).map(i => i.path);
    const choices = ['', ...folders.sort((a, b) => a.localeCompare(b))]
        .filter(p => p !== current && !selectedDirs.some(d => p === d || p.startsWith(d + '/')))
        .map(p => ({ label: p ? `/${p}` : '/ (shared root)', value: p }));
    if (!choices.length) {
        showToast('There is no other folder to move to');
        return;
    }

    const destination = await appDialog({
        title: `Move ${countLabel(items.length)}`,
        message: 'Choose a destination folder:',
        choices,
        buttons: [{ label: 'Next', value: true }]
    });
    if (destination === null) return;

    const label = destination ? `/${destination}` : '/ (shared root)';
    if (!await confirmDialog({
        title: 'Confirm move',
        message: `Move ${countLabel(items.length)} to ${label}?\n\n${describeItems(items)}`,
        confirmText: 'Move'
    })) return;
    runBulk('/files/bulk-move', { filecodes: items.map(i => i.code), destination }, 'Moved');
}

// openPreview/viewAsText moved to preview.js, shared with trash.html

// Resumable Chunked Upload
const CHUNK_SIZE = 5 * 1024 * 1024; // 5MB chunks

async function startChunkedUpload() {
    const fileInput = document.getElementById('fileInput');
    const files = fileInput.files;
    
    if (files.length === 0) return;

    document.getElementById('uploadProgressContainer').classList.remove('d-none');

    let successCount = 0;
    for (let i = 0; i < files.length; i++) {
        if (await uploadFile(files[i])) successCount++;
    }

    const statusText = document.getElementById('uploadStatusText');
    if (successCount === files.length) {
        statusText.innerText = "All uploads complete!";
        statusText.classList.remove('text-danger');
    } else {
        statusText.innerText = `${successCount} of ${files.length} file(s) uploaded - some failed.`;
        statusText.classList.add('text-danger');
    }
    setTimeout(() => {
        window.location.reload();
    }, 1500);
}

// Returns true if the file uploaded successfully, false otherwise - the caller
// uses this to report an accurate summary instead of always claiming success.
async function uploadFile(file) {
    // Math.ceil(0 / CHUNK_SIZE) is 0 for an empty file, which would make the
    // chunk loop below run zero times - the server would never even hear
    // about the upload. Math.max(1, ...) still sends exactly one (empty)
    // chunk for a 0-byte file, going through the normal merge path.
    const totalChunks = Math.max(1, Math.ceil(file.size / CHUNK_SIZE));
    document.getElementById('uploadStatusText').innerText = `Uploading ${file.name}...`;
    
    const fileUuid = crypto.randomUUID ? crypto.randomUUID() : Math.random().toString(36).substring(2) + Date.now().toString(36);

    try {
        const reserveRes = await fetch(`/api/storage/reserve?uuid=${fileUuid}&size=${file.size}`, { method: 'POST' });
        if (!reserveRes.ok) {
            const err = await reserveRes.json();
            document.getElementById('uploadStatusText').innerText = `Rejected: ${err.error} (${file.name})`;
            document.getElementById('uploadStatusText').classList.add('text-danger');
            return false; // Skip this file
        }
    } catch (e) {
        console.error("Storage reservation failed", e);
        return false;
    }

    for (let chunkIndex = 0; chunkIndex < totalChunks; chunkIndex++) {
        const start = chunkIndex * CHUNK_SIZE;
        const end = Math.min(start + CHUNK_SIZE, file.size);
        const chunk = file.slice(start, end);

        const formData = new FormData();
        formData.append('file', chunk);
        formData.append('filename', file.name);
        formData.append('relativePath', currentRelativePath || '');
        formData.append('chunkIndex', chunkIndex);
        formData.append('totalChunks', totalChunks);
        formData.append('uuid', fileUuid);

        try {
            const response = await fetch('/upload/chunk', {
                method: 'POST',
                body: formData
            });

            if (!response.ok) {
                // e.g. a 409 when a file with this name already exists - surface
                // the server's actual message instead of a generic failure.
                const body = await response.json().catch(() => null);
                throw new Error(body && body.message ? body.message : 'Chunk upload failed');
            }

            const progress = Math.round(((chunkIndex + 1) / totalChunks) * 100);
            document.getElementById('uploadProgressBar').style.width = `${progress}%`;
            document.getElementById('uploadPercentage').innerText = `${progress}%`;

        } catch (error) {
            console.error(error);
            document.getElementById('uploadStatusText').innerText = `Failed to upload ${file.name}: ${error.message}`;
            document.getElementById('uploadStatusText').classList.add('text-danger');
            fetch(`/api/storage/release?uuid=${fileUuid}`, { method: 'POST' });
            return false; // abort this file
        }
    }
    return true;
}

// System Metrics Fetcher
let metricsInterval = null;
const systemModalEl = document.getElementById('systemModal');
if (systemModalEl) {
    systemModalEl.addEventListener('show.bs.modal', () => {
        fetchMetrics();
        metricsInterval = setInterval(fetchMetrics, 2000);
    });
    systemModalEl.addEventListener('hide.bs.modal', () => {
        clearInterval(metricsInterval);
    });
}

async function fetchMetrics() {
    try {
        const [sysRes, storageRes] = await Promise.all([
            fetch('/api/system/metrics'),
            fetch('/api/storage/status')
        ]);
        const sys = await sysRes.json();
        const storage = await storageRes.json();
        
        const cpuText = document.getElementById('metric-cpu-text');
        if (cpuText) cpuText.innerText = sys.cpu + '%';
        const cpuBar = document.getElementById('metric-cpu-bar');
        if (cpuBar) cpuBar.style.width = sys.cpu + '%';
        
        const memUsedGB = (sys.memoryUsed / (1024**3)).toFixed(2);
        const memTotalGB = (sys.memoryTotal / (1024**3)).toFixed(2);
        const memPercent = (sys.memoryUsed / sys.memoryTotal) * 100;
        const memText = document.getElementById('metric-mem-text');
        if (memText) memText.innerText = `${memUsedGB} / ${memTotalGB} GB`;
        const memBar = document.getElementById('metric-mem-bar');
        if (memBar) memBar.style.width = memPercent + '%';
        
        const rxMB = (sys.networkDownload / (1024**2)).toFixed(2);
        const txMB = (sys.networkUpload / (1024**2)).toFixed(2);
        const rxText = document.getElementById('metric-net-rx');
        if (rxText) rxText.innerText = rxMB + ' MB/s';
        const txText = document.getElementById('metric-net-tx');
        if (txText) txText.innerText = txMB + ' MB/s';
        
        const limitGB = (storage.limit / (1024**3)).toFixed(2);
        const usedGB = (storage.used / (1024**3)).toFixed(2);
        const reservedGB = (storage.reserved / (1024**3)).toFixed(2);
        const remainingGB = (storage.remaining / (1024**3)).toFixed(2);
        const totalUsedGB = ((storage.used + storage.reserved) / (1024**3)).toFixed(2);
        
        const storageText = document.getElementById('metric-storage-text');
        if (storageText) storageText.innerText = `${totalUsedGB} GB / ${limitGB} GB`;
        const storageUsed = document.getElementById('metric-storage-used');
        if (storageUsed) storageUsed.style.width = (storage.used / storage.limit) * 100 + '%';
        const storageReserved = document.getElementById('metric-storage-reserved');
        if (storageReserved) storageReserved.style.width = (storage.reserved / storage.limit) * 100 + '%';
        const storageRemaining = document.getElementById('metric-storage-remaining');
        if (storageRemaining) storageRemaining.innerText = `${remainingGB} GB`;
    } catch (e) {
        console.error("Failed to fetch system metrics", e);
    }
}

// Network Nodes Management - live updates come via the /topic/nodes STOMP
// subscription in connectWebSocket() instead of polling.
document.getElementById('networkModal').addEventListener('show.bs.modal', function () {
    loadNodes();
    loadConflicts();
});

async function loadNodes() {
    try {
        const res = await fetch('/api/nodes');
        if (!res.ok) throw new Error('Failed to load nodes');
        const nodes = await res.json();
        const tbody = document.getElementById('nodesTableBody');

        tbody.innerHTML = nodes.map(node => {
            const statusClass = node.isWorking ? 'status-online' : 'status-offline';
            const lastActive = node.lastActive ? formatDateByTimezone(node.lastActive) : 'Never';
            return `
                <tr>
                    <td><span class="status-indicator ${statusClass}"></span></td>
                    <td>${escapeHtml(node.ipAddress)}</td>
                    <td>${node.port}</td>
                    <td class="small text-muted">${lastActive}</td>
                    <td>
                        <button class="file-action-btn" onclick="deleteNode(${node.id})" title="Delete"><span class="material-symbols-rounded" style="color: var(--md-sys-color-error);">delete</span></button>
                        <a href="http://${escapeHtml(node.ipAddress)}:${node.port}/" target="_blank" class="file-action-btn ms-1" title="Browse Remote Files"><span class="material-symbols-rounded" style="color: var(--md-sys-color-success);">open_in_new</span></a>
                    </td>
                </tr>
            `;
        }).join('');
    } catch (e) {
        console.error('Failed to load nodes', e);
    }
}

async function addNode() {
    const ip = document.getElementById('nodeIp').value;
    const port = document.getElementById('nodePort').value;
    if (!ip || !port) return;

    try {
        const res = await fetch('/api/nodes', {
            method: 'POST',
            headers: { 'Content-Type': 'application/json' },
            body: JSON.stringify({ ipAddress: ip, port: port, alias: ip })
        });
        if (!res.ok) throw new Error('Failed to add node');
        document.getElementById('nodeIp').value = '';
        loadNodes();
    } catch (e) {
        showToast('Failed to add node');
    }
}

async function testNode() {
    const ip = document.getElementById('nodeIp').value;
    const port = document.getElementById('nodePort').value;
    if (!ip || !port) return;

    try {
        const res = await fetch('/api/nodes/test', {
            method: 'POST',
            headers: { 'Content-Type': 'application/json' },
            body: JSON.stringify({ ipAddress: ip, port: port })
        });
        if (!res.ok) throw new Error('Test request failed');
        const result = await res.json();
        showToast(result.message);
    } catch (e) {
        showToast('Failed to test node');
    }
}

async function deleteNode(id) {
    try {
        const res = await fetch('/api/nodes/' + id, { method: 'DELETE' });
        if (!res.ok) throw new Error('Delete failed');
        loadNodes();
    } catch (e) {
        showToast('Failed to delete node');
    }
}

// Sync Controls
async function triggerSync() {
    showToast('Sync in progress...');
    try {
        await fetch('/api/sync/trigger', { method: 'POST' });
        showToast('Sync completed successfully');
        loadNodes();
        loadConflicts();
    } catch (e) {
        showToast('Sync failed');
    }
}

async function toggleAutoSync() {
    const enabled = document.getElementById('autoSyncToggle').checked;
    await fetch('/api/sync/toggle?enabled=' + enabled, { method: 'POST' });
}

// M3 Timezone chip selection handler
function selectTimezone(chipEl) {
    const tz = chipEl.getAttribute('data-tz');
    const label = chipEl.getAttribute('data-label');
    
    // Update chip active state
    document.querySelectorAll('#tzChipGroup .tz-chip').forEach(c => c.classList.remove('active'));
    chipEl.classList.add('active');
    
    // Update the hidden select and trigger formatDates
    const tzSelect = document.getElementById('timezoneSelect');
    if (tzSelect) {
        tzSelect.value = tz;
    }
    
    // Update zone label badge
    const zoneLabel = document.getElementById('tzZoneLabel');
    if (zoneLabel) zoneLabel.textContent = label;
    
    // Immediately update live clock
    updateTzLiveClock();
    
    formatDates();
}

// Live clock for timezone picker
function updateTzLiveClock() {
    const clockEl = document.getElementById('tzLiveClock');
    if (!clockEl) return;
    
    const tz = localStorage.getItem('fileTimezone') || 'Asia/Kolkata';
    try {
        const opts = { hour: '2-digit', minute: '2-digit', second: '2-digit', hour12: true };
        if (tz !== 'local') opts.timeZone = tz;
        clockEl.textContent = new Intl.DateTimeFormat('en-US', opts).format(new Date());
    } catch(e) {
        clockEl.textContent = new Date().toLocaleTimeString();
    }
}

function formatDates() {
    const tzSelect = document.getElementById('timezoneSelect');
    if (!tzSelect) return;
    const tz = tzSelect.value;
    localStorage.setItem('fileTimezone', tz);
    
    document.querySelectorAll('.file-item').forEach(item => {
        const epoch = parseInt(item.getAttribute('data-date'));
        if (isNaN(epoch)) return;
        
        const dateEl = item.querySelector('.file-date-display');
        if (!dateEl) return;
        
        dateEl.innerText = formatDateByTimezone(epoch);
    });

    if (document.getElementById('networkModal') && document.getElementById('networkModal').classList.contains('show')) {
        loadNodes();
        loadConflicts();
    }
    
    // Update live clock display
    updateTzLiveClock();
}

// Load sync state on page load
window.addEventListener('DOMContentLoaded', async () => {
    try {
        const res = await fetch('/api/sync/status');
        const status = await res.json();
        document.getElementById('autoSyncToggle').checked = status.enabled;
    } catch(e) {}
    
    let savedSort = localStorage.getItem('fileSortOrder') || 'name';
    let select = document.getElementById('sortSelect');
    if (select) {
        select.value = savedSort;
        sortFiles();
    }

    let savedTz = localStorage.getItem('fileTimezone') || 'Asia/Kolkata';
    let tzSelect = document.getElementById('timezoneSelect');
    if (tzSelect) {
        tzSelect.value = savedTz;
        // Sync chip group active state from saved timezone
        const chips = document.querySelectorAll('#tzChipGroup .tz-chip');
        chips.forEach(c => {
            c.classList.toggle('active', c.getAttribute('data-tz') === savedTz);
        });
        // Update zone label badge
        const activeChip = document.querySelector('#tzChipGroup .tz-chip.active');
        const zoneLabel = document.getElementById('tzZoneLabel');
        if (activeChip && zoneLabel) {
            zoneLabel.textContent = activeChip.getAttribute('data-label');
        }
        formatDates();
    }
    
    // Start live clock (update every second)
    updateTzLiveClock();
    setInterval(updateTzLiveClock, 1000);
    
    // Assign file icon classes based on extension
    assignFileIconClasses();

    // Grid (thumbnail) view - restore the saved list/grid preference and
    // build the grid's thumbnails regardless of which view is active
    // (hidden <img loading="lazy"> elements don't fetch, so this is cheap
    // when the grid isn't the visible view).
    applyViewMode();
    renderGridThumbnails();
    if (document.getElementById('selection-bar')) updateSelection(); // checkboxes the browser restored on back/forward

    // Live file-list updates (also used for chat); safe to call once up front.
    connectWebSocket();

    // Update storage strip
    updateStorageStrip();
});

async function loadConflicts() {
    try {
        const res = await fetch('/api/sync/conflicts');
        if (!res.ok) throw new Error('Failed to load conflicts');
        const conflictsMap = await res.json();
        const container = document.getElementById('conflictsContainer');

        const entries = Object.entries(conflictsMap);
        if (entries.length === 0) {
            container.innerHTML = '<span class="text-muted">No conflicts detected.</span>';
            return;
        }

        container.innerHTML = entries.map(([path, conflict]) => {
            const meta = conflict.remote;
            const displayDate = formatDateByTimezone(meta.lastModifiedEpoch || meta.lastModified);
            return `
                <div class="d-flex justify-content-between align-items-center mb-2 p-2 rounded" style="background: rgba(255, 255, 255, 0.05);">
                    <div>
                        <span class="d-block fw-bold text-light">${escapeHtml(meta.name)} <small class="text-secondary">(${escapeHtml(path)})</small></span>
                        <span class="text-muted">Remote Size: ${escapeHtml(meta.size)} | Remote Date: ${displayDate}</span>
                    </div>
                    <button class="btn btn-sm btn-outline-warning" onclick="resolveConflict('${encodeURIComponent(path)}', '${encodeURIComponent(conflict.baseUrl)}')">Resolve</button>
                </div>
            `;
        }).join('');
    } catch (e) {
        console.error('Failed to load conflicts', e);
    }
}

// Accepts the remote copy of a conflicting file, overwriting the local one.
async function resolveConflict(relativePath, baseUrl) {
    try {
        const res = await fetch(`/api/sync/resolve?relativePath=${relativePath}&baseUrl=${baseUrl}`, { method: 'POST' });
        if (!res.ok) throw new Error('Failed to resolve conflict');
        showToast('Conflict resolved - remote copy downloaded.');
        loadConflicts();
    } catch (e) {
        console.error('Failed to resolve conflict', e);
        showToast('Failed to resolve conflict.');
    }
}

// System IPs and QR Code functions
async function showSystemIps() {
    try {
        const res = await fetch('/ip/system');
        const ipMap = await res.json();
        const tbody = document.getElementById('ipTableBody');
        tbody.innerHTML = '';
        
        for (const [nic, ip] of Object.entries(ipMap)) {
            tbody.innerHTML += `
                <tr>
                    <td class="fw-medium">${escapeHtml(nic)}</td>
                    <td>${escapeHtml(ip)}</td>
                </tr>
            `;
        }
        new bootstrap.Modal(document.getElementById('ipModal')).show();
    } catch (error) {
        console.error("Failed to fetch system IPs", error);
        showToast('Failed to fetch system IPs', 4000);
    }
}

async function showQrCode() {
    const qrContainer = document.getElementById('qrCodesContainer');
    qrContainer.innerHTML = ''; // clear previous QRs

    try {
        const res = await fetch('/ip/system');
        const ipMap = await res.json();
        
        const port = window.location.port ? ':' + window.location.port : '';
        const path = window.location.pathname + window.location.search;
        const protocol = window.location.protocol;

        if (Object.keys(ipMap).length === 0) {
            throw new Error("No IPs found");
        }

        let isFirst = true;
        for (const [nic, ip] of Object.entries(ipMap)) {
            const url = `${protocol}//${ip}${port}${path}`;
            
            const itemDiv = document.createElement('div');
            itemDiv.className = `carousel-item ${isFirst ? 'active' : ''}`;
            itemDiv.innerHTML = `
                <div class="d-flex justify-content-center">
                    <div class="text-center">
                        <div class="p-3 bg-white rounded-4 shadow-sm mb-2" style="border: 2px solid var(--border-color);">
                            <div id="qr-${ip.replace(/\./g, '-')}" class="d-flex justify-content-center"></div>
                        </div>
                        <div class="fw-medium text-light">${nic}</div>
                        <div class="small text-secondary">${ip}</div>
                    </div>
                </div>
            `;
            qrContainer.appendChild(itemDiv);

            new QRCode(document.getElementById(`qr-${ip.replace(/\./g, '-')}`), {
                text: url,
                width: 180,
                height: 180,
                colorDark : "#000000",
                colorLight : "#ffffff",
                correctLevel : QRCode.CorrectLevel.H
            });
            isFirst = false;
        }

        // Hide carousel controls if only one QR code
        const prevBtn = document.querySelector('#qrCarousel .carousel-control-prev');
        const nextBtn = document.querySelector('#qrCarousel .carousel-control-next');
        const numItems = Object.keys(ipMap).length;
        if (numItems <= 1) {
            if (prevBtn) prevBtn.style.display = 'none';
            if (nextBtn) nextBtn.style.display = 'none';
        } else {
            if (prevBtn) prevBtn.style.display = '';
            if (nextBtn) nextBtn.style.display = '';
        }

    } catch (e) {
        console.error('Failed to load system IPs for QR codes', e);
        // Fallback to current URL if fetching IPs fails
        const url = window.location.href;
        const itemDiv = document.createElement('div');
        itemDiv.className = 'carousel-item active';
        itemDiv.innerHTML = `
            <div class="d-flex justify-content-center">
                <div class="text-center">
                    <div class="p-3 bg-white rounded-4 shadow-sm mb-2" style="border: 2px solid var(--border-color);">
                        <div id="qr-fallback" class="d-flex justify-content-center"></div>
                    </div>
                    <div class="fw-medium text-light">Current URL</div>
                </div>
            </div>
        `;
        qrContainer.appendChild(itemDiv);

        new QRCode(document.getElementById('qr-fallback'), {
            text: url,
            width: 180,
            height: 180,
            colorDark : "#000000",
            colorLight : "#ffffff",
            correctLevel : QRCode.CorrectLevel.H
        });

        const prevBtn = document.querySelector('#qrCarousel .carousel-control-prev');
        const nextBtn = document.querySelector('#qrCarousel .carousel-control-next');
        if (prevBtn) prevBtn.style.display = 'none';
        if (nextBtn) nextBtn.style.display = 'none';
    }
    
    new bootstrap.Modal(document.getElementById('qrModal')).show();
}

function copyCurrentUrl() {
    copyToClipboard(null, window.location.href, 'Link copied to clipboard!');
}

// Resumable Download UI Logic
let currentDownloadController = null;
let downloadState = {
    url: '',
    filename: '',
    totalBytes: 0,
    downloadedBytes: 0,
    paused: false,
    chunks: []
};

async function startDownloadInUI(url, filename, size) {
    if (!url || !filename) {
        console.error('Missing download info');
        return;
    }

    downloadState = {
        url: url,
        filename: filename,
        totalBytes: parseInt(size) || 0,
        downloadedBytes: 0,
        paused: false,
        chunks: [], // only used as a fallback when File System Access isn't available
        writable: null
    };

    // Stream straight to disk when the browser supports it, instead of buffering
    // the whole file in memory first — large files would otherwise exhaust RAM.
    if (window.showSaveFilePicker) {
        try {
            const handle = await window.showSaveFilePicker({ suggestedName: filename });
            downloadState.writable = await handle.createWritable();
        } catch (e) {
            if (e.name === 'AbortError') return; // user cancelled the save dialog
            console.warn('File System Access unavailable, falling back to in-memory download', e);
        }
    }

    const statusText = document.getElementById('downloadStatusText');
    const percentageText = document.getElementById('downloadPercentage');
    const progressBar = document.getElementById('downloadProgressBar');
    const downloadedText = document.getElementById('downloadDownloaded');
    const speedText = document.getElementById('downloadSpeed');
    const pauseBtn = document.getElementById('pauseResumeBtn');

    if (statusText) {
        statusText.innerText = `Downloading ${filename}...`;
        statusText.classList.remove('text-danger');
    }
    if (percentageText) percentageText.innerText = '0%';
    if (progressBar) progressBar.style.width = '0%';
    if (downloadedText) downloadedText.innerText = `0 MB / ${(downloadState.totalBytes / (1024*1024)).toFixed(2)} MB`;
    if (speedText) speedText.innerText = `0 MB/s`;
    
    if (pauseBtn) {
        pauseBtn.innerHTML = `<span class="material-symbols-rounded">pause</span> Pause`;
        pauseBtn.className = 'btn btn-surface';
        pauseBtn.disabled = false;
    }
    
    const modalEl = document.getElementById('downloadModal');
    if (modalEl) {
        const modal = new bootstrap.Modal(modalEl);
        modal.show();
    } else {
        console.error('Download modal not found');
    }
    
    await fetchDownloadChunk();
}

async function fetchDownloadChunk() {
    if (downloadState.paused) return;

    const start = downloadState.downloadedBytes;
    const end = Math.min(start + CHUNK_SIZE - 1, downloadState.totalBytes - 1);
    
    if (start >= downloadState.totalBytes) {
        await finishDownload();
        return;
    }
    
    currentDownloadController = new AbortController();
    
    try {
        const startTime = Date.now();
        const response = await fetch(downloadState.url, {
            headers: {
                'Range': `bytes=${start}-${end}`
            },
            signal: currentDownloadController.signal
        });
        
        if (!response.ok && response.status !== 206) {
            throw new Error('Download failed');
        }
        
        const blob = await response.blob();
        if (downloadState.writable) {
            await downloadState.writable.write(blob);
        } else {
            downloadState.chunks.push(blob);
        }
        downloadState.downloadedBytes += blob.size;
        
        const endTime = Date.now();
        const durationSeconds = (endTime - startTime) / 1000;
        let speed = 0;
        if (durationSeconds > 0) {
            speed = (blob.size / (1024 * 1024)) / durationSeconds;
        }
        
        updateDownloadUI(speed);
        
        // Continue downloading the next chunk
        fetchDownloadChunk();
    } catch (e) {
        if (e.name === 'AbortError') {
            // expected: pause/cancel aborts the in-flight chunk request
        } else {
            console.error('Download error:', e);
            document.getElementById('downloadStatusText').innerText = 'Error downloading file.';
            document.getElementById('downloadStatusText').classList.add('text-danger');
        }
    }
}

function updateDownloadUI(speed) {
    const progress = Math.round((downloadState.downloadedBytes / downloadState.totalBytes) * 100);
    document.getElementById('downloadPercentage').innerText = `${progress}%`;
    document.getElementById('downloadProgressBar').style.width = `${progress}%`;
    document.getElementById('downloadDownloaded').innerText = `${(downloadState.downloadedBytes / (1024*1024)).toFixed(2)} MB / ${(downloadState.totalBytes / (1024*1024)).toFixed(2)} MB`;
    if (speed !== undefined) {
        document.getElementById('downloadSpeed').innerText = `${speed.toFixed(2)} MB/s`;
    }
}

function toggleDownloadPause() {
    let btn = document.getElementById('pauseResumeBtn');
    if (downloadState.paused) {
        downloadState.paused = false;
        btn.innerHTML = `<span class="material-symbols-rounded">pause</span> Pause`;
        btn.className = 'btn btn-surface';
        document.getElementById('downloadStatusText').innerText = `Downloading ${downloadState.filename}...`;
        fetchDownloadChunk();
    } else {
        downloadState.paused = true;
        if (currentDownloadController) {
            currentDownloadController.abort();
        }
        btn.innerHTML = `<span class="material-symbols-rounded">play_arrow</span> Resume`;
        btn.className = 'btn btn-premium';
        document.getElementById('downloadStatusText').innerText = `Paused ${downloadState.filename}...`;
        document.getElementById('downloadSpeed').innerText = `0 MB/s`;
    }
}

function cancelDownload() {
    downloadState.paused = true;
    if (currentDownloadController) {
        currentDownloadController.abort();
    }
    if (downloadState.writable) {
        downloadState.writable.abort().catch(() => {});
        downloadState.writable = null;
    }
    downloadState.chunks = [];
}

async function finishDownload() {
    document.getElementById('downloadStatusText').innerText = `Finishing download...`;
    document.getElementById('pauseResumeBtn').disabled = true;

    if (downloadState.writable) {
        await downloadState.writable.close();
    } else {
        const finalBlob = new Blob(downloadState.chunks);
        const url = URL.createObjectURL(finalBlob);

        const a = document.createElement('a');
        a.href = url;
        a.download = downloadState.filename;
        document.body.appendChild(a);
        a.click();
        document.body.removeChild(a);
        URL.revokeObjectURL(url);
    }

    document.getElementById('downloadStatusText').innerText = `Download Complete!`;
    document.getElementById('downloadProgressBar').classList.remove('progress-bar-animated');
    document.getElementById('downloadProgressBar').classList.add('bg-success');
    
    setTimeout(() => {
        let modal = bootstrap.Modal.getInstance(document.getElementById('downloadModal'));
        if(modal) modal.hide();
        document.getElementById('downloadProgressBar').classList.add('progress-bar-animated');
        document.getElementById('downloadProgressBar').classList.remove('bg-success');
        downloadState.chunks = []; // free memory
    }, 2000);
}

// Drag & Drop Upload Logic
const dropZone = document.getElementById('drop-zone-overlay');
let dragCounter = 0;

document.addEventListener('dragenter', (e) => {
    e.preventDefault();
    dragCounter++;
    if (dropZone) dropZone.classList.remove('d-none');
});

document.addEventListener('dragleave', (e) => {
    e.preventDefault();
    dragCounter--;
    if (dragCounter === 0 && dropZone) {
        dropZone.classList.add('d-none');
    }
});

document.addEventListener('dragover', (e) => {
    e.preventDefault();
});

document.addEventListener('drop', (e) => {
    e.preventDefault();
    dragCounter = 0;
    if (dropZone) dropZone.classList.add('d-none');
    
    if (e.dataTransfer.files && e.dataTransfer.files.length > 0) {
        const fileInput = document.getElementById('fileInput');
        fileInput.files = e.dataTransfer.files;
        new bootstrap.Modal(document.getElementById('uploadModal')).show();
    }
});

// Chat Profile & WebSocket Variables
let stompClient = null;
let chatProfile = {
    name: localStorage.getItem('chatProfileName') || '',
    avatar: localStorage.getItem('chatProfileAvatar') || ''
};

function toggleChatSettings() {
    const settingsDiv = document.getElementById('chatProfileSettings');
    if (settingsDiv.classList.contains('d-none')) {
        document.getElementById('chatProfileName').value = chatProfile.name;
        document.getElementById('chatProfileAvatar').value = chatProfile.avatar;
        settingsDiv.classList.remove('d-none');
    } else {
        settingsDiv.classList.add('d-none');
    }
}

function saveChatProfile() {
    chatProfile.name = document.getElementById('chatProfileName').value.trim();
    chatProfile.avatar = document.getElementById('chatProfileAvatar').value.trim();
    localStorage.setItem('chatProfileName', chatProfile.name);
    localStorage.setItem('chatProfileAvatar', chatProfile.avatar);
    toggleChatSettings();
    // Re-render chats to show updated profile
    renderChatMessages(window.currentChats || []);
}

function connectWebSocket() {
    if (stompClient && stompClient.connected) return;
    const socket = new SockJS('/ws');
    stompClient = Stomp.over(socket);
    stompClient.debug = null; // disable debug logs
    stompClient.connect({}, function (frame) {
        stompClient.subscribe('/topic/public', function (chatMessage) {
            const chat = JSON.parse(chatMessage.body);
            window.currentChats.push(chat);
            appendChatMessage(chat);
        });
        stompClient.subscribe('/topic/files', function () {
            if (bulkInProgress) return; // runBulk reloads on its own once its result is shown
            // Avoid reloading out from under an open modal (an in-progress upload
            // or resumable download keeps its modal open for the whole transfer).
            if (document.body.classList.contains('modal-open')) {
                showToast('Files changed on this device. Refresh when ready.');
                return;
            }
            showToast('Files changed — refreshing...', 1200);
            setTimeout(() => window.location.reload(), 1200);
        });
        stompClient.subscribe('/topic/clipboard', function () {
            if (document.getElementById('clipboardModal')?.classList.contains('show')) {
                loadClipboards();
            }
        });
        stompClient.subscribe('/topic/nodes', function () {
            if (document.getElementById('networkModal')?.classList.contains('show')) {
                loadNodes();
                loadConflicts();
            }
        });
    }, function(error) {
        console.error('STOMP error:', error);
        setTimeout(connectWebSocket, 5000);
    });
}

// Chat Functions
document.getElementById('chatModal')?.addEventListener('show.bs.modal', () => {
    loadChats();
    connectWebSocket();
});

window.currentChats = [];

async function loadChats() {
    try {
        const res = await fetch('/api/chat');
        if (!res.ok) throw new Error('Failed to load chat history');
        window.currentChats = await res.json();
        renderChatMessages(window.currentChats);
    } catch (e) {
        console.error('Failed to load chat history', e);
    }
}

function renderChatMessages(chats) {
    const container = document.getElementById('chatMessages');
    container.innerHTML = chats.map(buildChatHtml).join('');
    container.scrollTop = container.scrollHeight;
}

function appendChatMessage(chat) {
    const container = document.getElementById('chatMessages');
    container.innerHTML += buildChatHtml(chat);
    container.scrollTop = container.scrollHeight;
}

function buildChatHtml(chat) {
    const time = formatDateByTimezone(chat.timestamp);
    const displayName = chat.senderName || chat.senderIp || 'Anonymous';

    // Default avatar if none provided — generated locally (no outbound internet,
    // unlike the old api.dicebear.com call, which is pointless on an offline LAN).
    let avatarUrl = chat.senderAvatar;
    if (!avatarUrl) {
        const hash = displayName.split('').reduce((a, b) => { a = ((a << 5) - a) + b.charCodeAt(0); return a & a }, 0);
        const hue = Math.abs(hash) % 360;
        const initial = escapeHtml((displayName.trim()[0] || '?').toUpperCase());
        const svg = `<svg xmlns="http://www.w3.org/2000/svg" width="40" height="40"><rect width="40" height="40" fill="hsl(${hue},55%,45%)"/><text x="50%" y="54%" font-family="sans-serif" font-size="18" fill="white" text-anchor="middle" dominant-baseline="middle">${initial}</text></svg>`;
        avatarUrl = `data:image/svg+xml,${encodeURIComponent(svg)}`;
    }

    const isMe = chatProfile.name && chat.senderName === chatProfile.name;
    const bubbleClass = isMe ? 'bg-primary text-white ms-auto' : 'bg-white text-dark border';
    const alignClass = isMe ? 'flex-row-reverse' : '';
    const textObj = isMe ? 'text-end' : 'text-start';

    return `
        <div class="d-flex align-items-end mb-3 ${alignClass}">
            <img src="${escapeHtml(avatarUrl)}" alt="Avatar" class="rounded-circle shadow-sm mx-2" style="width: 40px; height: 40px; object-fit: cover;">
            <div class="${textObj}" style="max-width: 75%;">
                <small class="text-muted mb-1 d-block" style="font-size: 0.75rem;">${escapeHtml(displayName)} • ${time}</small>
                <div class="p-2 rounded shadow-sm ${bubbleClass}" style="word-wrap: break-word; font-size: 0.95rem;">
                    ${escapeHtml(chat.message)}
                </div>
            </div>
            ${isMe ? `<button class="file-action-btn" onclick="deleteChat(${chat.id})" style="width:28px;height:28px;"><span class="material-symbols-rounded" style="font-size:16px;color:var(--md-sys-color-error);">delete</span></button>` : ''}
        </div>
    `;
}

async function sendChatMessage() {
    const input = document.getElementById('chatInput');
    const msg = input.value.trim();
    if (!msg) return;

    try {
        if (stompClient && stompClient.connected) {
            const chatMessage = {
                message: msg,
                senderName: chatProfile.name,
                senderAvatar: chatProfile.avatar
            };
            stompClient.send("/app/chat.sendMessage", {}, JSON.stringify(chatMessage));
            input.value = '';
        } else {
            // Fallback to REST
            const res = await fetch('/api/chat', {
                method: 'POST',
                headers: { 'Content-Type': 'application/json' },
                body: JSON.stringify({ message: msg, senderName: chatProfile.name, senderAvatar: chatProfile.avatar })
            });
            if (!res.ok) throw new Error('Failed to send message');
            input.value = '';
            loadChats();
        }
    } catch (e) {
        showToast('Failed to send message');
    }
}

async function deleteChat(id) {
    if (!id) return;
    try {
        const res = await fetch(`/api/chat/${id}`, { method: 'DELETE' });
        if (!res.ok) throw new Error('Delete failed');
        loadChats();
    } catch (e) {
        showToast('Failed to delete message');
    }
}

async function clearAllChats() {
    if (!await confirmDialog({ title: 'Clear chat history', message: 'Are you sure you want to clear all chat history?', confirmText: 'Clear', danger: true })) return;
    try {
        const res = await fetch('/api/chat', { method: 'DELETE' });
        if (!res.ok) throw new Error('Clear failed');
        loadChats();
    } catch (e) {
        showToast('Failed to clear chat history');
    }
}

// Clipboard Functions
document.getElementById('clipboardModal')?.addEventListener('show.bs.modal', loadClipboards);

function escapeHtml(unsafe) {
    return (unsafe || '').toString()
         .replace(/&/g, "&amp;")
         .replace(/</g, "&lt;")
         .replace(/>/g, "&gt;")
         .replace(/"/g, "&quot;")
         .replace(/'/g, "&#039;");
}

function copyClipboardItem(btn) {
    const text = decodeURIComponent(btn.getAttribute('data-clipboard'));
    copyToClipboard(btn, text);
}

async function loadClipboards() {
    try {
        const res = await fetch('/api/clipboard');
        if (!res.ok) throw new Error('Failed to load clipboard');
        const items = await res.json();
        const container = document.getElementById('clipboardItems');

        container.innerHTML = items.map(item => {
            const time = formatDateByTimezone(item.timestamp);
            const safeContent = escapeHtml(item.content);
            const encodedContent = encodeURIComponent(item.content);
            return `
                <div class="mb-3 p-3 rounded-3" style="background: var(--md-sys-color-surface-container-low); border: 1px solid var(--md-sys-color-outline-variant);">
                    <div class="d-flex justify-content-between align-items-center mb-2">
                        <small style="color: var(--md-sys-color-on-surface-variant);">${escapeHtml(item.senderIp) || 'Unknown'} - ${time}</small>
                        <div>
                            <button class="btn btn-sm btn-outline-secondary py-0 px-2 me-1" data-clipboard="${encodedContent}" onclick="copyClipboardItem(this)"><span class="material-symbols-rounded" style="font-size:14px;">content_copy</span> Copy</button>
                            <button class="file-action-btn" style="width:28px;height:28px;display:inline-flex;" onclick="deleteClipboard(${item.id})"><span class="material-symbols-rounded" style="font-size:16px;color:var(--md-sys-color-error);">delete</span></button>
                        </div>
                    </div>
                    <div style="color: var(--md-sys-color-on-surface); white-space: pre-wrap; word-wrap: break-word;">${safeContent}</div>
                </div>
            `;
        }).join('');
        container.scrollTop = container.scrollHeight;
    } catch (e) {
        console.error('Failed to load clipboard', e);
    }
}

async function sendClipboardItem() {
    const input = document.getElementById('clipboardInput');
    const content = input.value.trim();
    if (!content) return;

    try {
        const res = await fetch('/api/clipboard', {
            method: 'POST',
            headers: { 'Content-Type': 'application/json' },
            body: JSON.stringify({ content: content })
        });
        if (!res.ok) throw new Error('Failed to send clipboard item');
        input.value = '';
        loadClipboards();
    } catch (e) {
        showToast('Failed to send clipboard item');
    }
}

async function deleteClipboard(id) {
    try {
        const res = await fetch(`/api/clipboard/${id}`, { method: 'DELETE' });
        if (!res.ok) throw new Error('Delete failed');
        loadClipboards();
    } catch (e) {
        showToast('Failed to delete clipboard item');
    }
}

async function clearAllClipboards() {
    if (!await confirmDialog({ title: 'Clear clipboard history', message: 'Are you sure you want to clear all clipboard history?', confirmText: 'Clear', danger: true })) return;
    try {
        const res = await fetch('/api/clipboard', { method: 'DELETE' });
        if (!res.ok) throw new Error('Clear failed');
        loadClipboards();
    } catch (e) {
        showToast('Failed to clear clipboard history');
    }
}

function copyToClipboard(btn, text, toastMessage) {
    const onSuccess = () => {
        if (!btn) {
            showToast(toastMessage || 'Copied to clipboard!');
            return;
        }
        const originalText = btn.innerHTML;
        btn.innerHTML = '<span class="material-symbols-rounded" style="font-size:14px;">check</span> Copied!';
        btn.classList.replace('btn-outline-secondary', 'btn-success');
        btn.classList.add('text-white');
        setTimeout(() => {
            btn.innerHTML = originalText;
            btn.classList.replace('btn-success', 'btn-outline-secondary');
            btn.classList.remove('text-white');
        }, 2000);
    };

    if (navigator.clipboard && window.isSecureContext) {
        navigator.clipboard.writeText(text).then(onSuccess);
    } else {
        const textArea = document.createElement("textarea");
        textArea.value = text;
        textArea.style.position = "absolute";
        textArea.style.left = "-999999px";
        document.body.appendChild(textArea);
        textArea.select();
        try {
            document.execCommand('copy');
            onSuccess();
        } catch (error) {
            console.error("Failed to copy text", error);
        }
        document.body.removeChild(textArea);
    }
}

// Theme & Background Management
let petalInterval = null;

function managePetals(themeName) {
    if (themeName === 'blossom') {
        if (!petalInterval) {
            petalInterval = setInterval(createPetal, 400);
        }
    } else {
        if (petalInterval) {
            clearInterval(petalInterval);
            petalInterval = null;
        }
        document.querySelectorAll('.cherry-petal').forEach(p => p.remove());
    }
}

function createPetal() {
    const petal = document.createElement('div');
    petal.className = 'cherry-petal';
    petal.style.left = Math.random() * 100 + 'vw';
    petal.style.animationDuration = (Math.random() * 3 + 4) + 's';
    petal.style.opacity = Math.random() * 0.5 + 0.3;
    
    // Slight size variations
    const size = Math.random() * 10 + 10;
    petal.style.width = size + 'px';
    petal.style.height = size + 'px';
    
    document.body.appendChild(petal);
    setTimeout(() => {
        if(petal.parentNode) petal.remove();
    }, 8000);
}

function changeTheme(themeName) {
    document.documentElement.setAttribute('data-theme', themeName);
    localStorage.setItem('syncTheme', themeName);
    managePetals(themeName);
}

function applyCustomBg() {
    let urlInput = document.getElementById('bgImageUrl').value.trim();
    let fileInput = document.getElementById('bgImageFile').files[0];
    let sizeSelect = document.getElementById('bgSizeSelect').value; // format: size_position_repeat
    
    let parts = sizeSelect.split('_');
    let bgSize = parts[0];
    let bgPos = parts[1];
    let bgRepeat = parts[2];

    const saveAndApply = (bgUrl) => {
        // Warning: LocalStorage has a 5MB limit. Base64 images might exceed this.
        // We catch quota errors if the user uploads a large image.
        try {
            localStorage.setItem('syncBgImage', bgUrl);
            localStorage.setItem('syncBgSize', bgSize);
            localStorage.setItem('syncBgPos', bgPos);
            localStorage.setItem('syncBgRepeat', bgRepeat);
        } catch (e) {
            console.warn("Could not save background to localStorage, possibly too large.", e);
            showToast('Image too large to save permanently');
        }
        
        document.documentElement.style.setProperty('--body-bg-image', `url('${bgUrl}')`);
        document.documentElement.style.setProperty('--body-bg-size', bgSize);
        document.documentElement.style.setProperty('--body-bg-position', bgPos);
        document.documentElement.style.setProperty('--body-bg-repeat', bgRepeat);
        
        // Hide modal
        let modalEl = document.getElementById('bgSettingsModal');
        if (modalEl) {
            let modal = bootstrap.Modal.getInstance(modalEl);
            if(modal) modal.hide();
        }
    };

    if (fileInput) {
        let reader = new FileReader();
        reader.onload = function(e) {
            saveAndApply(e.target.result);
        };
        reader.readAsDataURL(fileInput);
    } else if (urlInput) {
        saveAndApply(urlInput);
    } else {
        showToast('Please provide an image URL or upload a file');
    }
}

function clearCustomBg() {
    localStorage.removeItem('syncBgImage');
    localStorage.removeItem('syncBgSize');
    localStorage.removeItem('syncBgPos');
    localStorage.removeItem('syncBgRepeat');
    
    document.documentElement.style.removeProperty('--body-bg-image');
    document.documentElement.style.removeProperty('--body-bg-size');
    document.documentElement.style.removeProperty('--body-bg-position');
    document.documentElement.style.removeProperty('--body-bg-repeat');
    
    document.getElementById('bgImageUrl').value = '';
    document.getElementById('bgImageFile').value = '';
    
    let modalEl = document.getElementById('bgSettingsModal');
    if (modalEl) {
        let modal = bootstrap.Modal.getInstance(modalEl);
        if(modal) modal.hide();
    }
}

function initThemeAndBg() {
    let savedTheme = localStorage.getItem('syncTheme') || 'light';
    changeTheme(savedTheme);
    
    let savedBg = localStorage.getItem('syncBgImage');
    if (savedBg) {
        document.documentElement.style.setProperty('--body-bg-image', `url('${savedBg}')`);
        document.documentElement.style.setProperty('--body-bg-size', localStorage.getItem('syncBgSize') || 'cover');
        document.documentElement.style.setProperty('--body-bg-position', localStorage.getItem('syncBgPos') || 'center');
        document.documentElement.style.setProperty('--body-bg-repeat', localStorage.getItem('syncBgRepeat') || 'no-repeat');
    }
}

async function runSpeedTest(mode) {
    const size = document.getElementById('speedTestSize').value;
    const speedEl = document.getElementById('speedTestSpeed');
    const statusEl = document.getElementById('speedTestStatus');
    const resultBox = document.getElementById('speedTestResult');
    const btnDown = document.getElementById('btnTestDownload');
    const btnUp = document.getElementById('btnTestUpload');
    
    resultBox.classList.remove('d-none');
    speedEl.innerText = '-- MB/s';
    btnDown.disabled = true;
    btnUp.disabled = true;
    
    if (mode === 'download') {
        statusEl.innerText = `Testing Download (${size}MB)...`;
        
        const startTime = Date.now();
        try {
            const response = await fetch(`/api/speedtest/download?sizeMB=${size}`);
            const blob = await response.blob();
            const endTime = Date.now();
            
            const durationSec = (endTime - startTime) / 1000;
            const sizeInBytes = blob.size;
            const speedMbps = (sizeInBytes / 1024 / 1024) / durationSec;
            
            speedEl.innerText = speedMbps.toFixed(2) + ' MB/s';
            statusEl.innerText = 'Download Test Complete';
        } catch (e) {
            speedEl.innerText = 'Error';
            statusEl.innerText = 'Failed to connect';
        }
    } else if (mode === 'upload') {
        statusEl.innerText = `Generating dummy data...`;
        
        // Generate random bytes for the file
        const totalBytes = size * 1024 * 1024;
        const array = new Uint8Array(totalBytes);
        const blob = new Blob([array], {type: 'application/octet-stream'});
        const formData = new FormData();
        formData.append('file', blob, 'speedtest.dummy');
        
        statusEl.innerText = `Testing Upload (${size}MB)...`;
        const startTime = Date.now();
        
        try {
            const xhr = new XMLHttpRequest();
            xhr.open('POST', '/api/speedtest/upload', true);
            
            xhr.upload.onprogress = function(e) {
                if (e.lengthComputable) {
                    const durationSec = (Date.now() - startTime) / 1000;
                    if(durationSec > 0.5) {
                        const speedMbps = (e.loaded / 1024 / 1024) / durationSec;
                        speedEl.innerText = speedMbps.toFixed(2) + ' MB/s';
                    }
                }
            };
            
            xhr.onload = function() {
                if (xhr.status === 200) {
                    const durationSec = (Date.now() - startTime) / 1000;
                    const speedMbps = (totalBytes / 1024 / 1024) / durationSec;
                    speedEl.innerText = speedMbps.toFixed(2) + ' MB/s';
                    statusEl.innerText = 'Upload Test Complete';
                } else {
                    speedEl.innerText = 'Error';
                    statusEl.innerText = 'Server rejected upload';
                }
                btnDown.disabled = false;
                btnUp.disabled = false;
            };
            
            xhr.onerror = function() {
                speedEl.innerText = 'Error';
                statusEl.innerText = 'Network error';
                btnDown.disabled = false;
                btnUp.disabled = false;
            };
            
            xhr.send(formData);
            return; // Exit early since XHR is async and buttons are handled
        } catch (e) {
            speedEl.innerText = 'Error';
            statusEl.innerText = 'Failed to execute';
        }
    }
    
    btnDown.disabled = false;
    btnUp.disabled = false;
}

initThemeAndBg();