// Shared file preview logic - used by index.html (main browser) and trash.html.
// Requires a modal with ids previewModal/previewTitle/previewBody/previewDownloadBtn.

function openPreview(url, name, fileType) {
    document.getElementById('previewTitle').innerText = name;
    document.getElementById('previewDownloadBtn').href = url;
    let body = document.getElementById('previewBody');
    body.innerHTML = ''; // clear

    fileType = (fileType || '').toLowerCase();

    // Spring's MediaTypeFactory reports SVG as subtype "svg+xml", not "svg".
    if (['jpg', 'jpeg', 'png', 'gif', 'svg', 'svg+xml', 'webp', 'bmp', 'ico', 'avif'].includes(fileType)) {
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
    } else if (['mp3', 'wav', 'flac', 'aac'].includes(fileType)) {
        let audio = document.createElement('audio');
        audio.src = url;
        audio.controls = true;
        audio.style.width = '100%';
        body.appendChild(audio);
    } else if (['pdf', 'txt', 'md', 'html', 'json'].includes(fileType)) {
        let iframe = document.createElement('iframe');
        iframe.src = url;
        iframe.style.width = '100%';
        iframe.style.height = '80vh';
        iframe.style.border = 'none';
        iframe.style.background = '#fff';
        body.appendChild(iframe);
    } else {
        // Unknown/no extension and any other text-related extension (csv, log,
        // xml, yml, java, py, js, css, ...) - offer a manual "View as Text"
        // button instead of guessing it's safe to render automatically.
        body.innerHTML = `<div class="p-5 text-center" style="color: var(--md-sys-color-on-surface-variant);">
            <span class="material-symbols-rounded d-block mb-3" style="font-size: 72px;">draft</span>
            <p>Preview not available for ${fileType ? '.' + fileType : 'this'} files.</p>
            <button type="button" class="btn btn-surface btn-sm" onclick="viewAsText('${url}')">
                <span class="material-symbols-rounded">description</span> View as Text
            </button>
        </div>`;
    }

    new bootstrap.Modal(document.getElementById('previewModal')).show();
}

async function viewAsText(url) {
    const body = document.getElementById('previewBody');
    body.innerHTML = '<div class="p-5 text-center"><div class="spinner-border spinner-border-sm text-primary"></div></div>';
    try {
        const res = await fetch(url);
        if (!res.ok) throw new Error('Failed to load');
        const text = await res.text();
        const pre = document.createElement('pre');
        pre.style.maxHeight = '80vh';
        pre.style.width = '100%';
        pre.style.overflow = 'auto';
        pre.style.whiteSpace = 'pre-wrap';
        pre.style.wordBreak = 'break-word';
        pre.className = 'p-3 text-start m-0';
        pre.textContent = text; // textContent, never innerHTML - file content is untrusted
        body.innerHTML = '';
        body.appendChild(pre);
    } catch (e) {
        body.innerHTML = '<div class="p-5 text-center text-danger">Failed to load file as text.</div>';
    }
}
