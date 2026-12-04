// Promise-based replacements for the browser's confirm()/prompt(), built on one reusable Bootstrap modal.
// All text is set with textContent, so file names and other untrusted values are safe to pass in.

function ensureAppDialog() {
    let el = document.getElementById('appDialog');
    if (el) return el;
    document.body.insertAdjacentHTML('beforeend', `
        <div class="modal fade" id="appDialog" tabindex="-1" aria-labelledby="appDialogTitle" aria-describedby="appDialogMessage">
            <div class="modal-dialog modal-dialog-centered">
                <form class="modal-content surface-modal" novalidate>
                    <div class="modal-header">
                        <h5 class="modal-title fs-6 fw-semibold text-break" id="appDialogTitle"></h5>
                        <button type="button" class="btn-close shadow-none" data-bs-dismiss="modal" aria-label="Close"></button>
                    </div>
                    <div class="modal-body">
                        <p class="mb-0 text-break" id="appDialogMessage" style="white-space: pre-line;"></p>
                        <div id="appDialogInputWrap" class="mt-3">
                            <input type="text" class="form-control" id="appDialogInput" autocomplete="off" spellcheck="false" aria-describedby="appDialogError">
                            <div class="invalid-feedback" id="appDialogError" role="alert"></div>
                        </div>
                        <select class="form-select mt-3" id="appDialogSelect"></select>
                    </div>
                    <div class="modal-footer py-3" id="appDialogButtons"></div>
                </form>
            </div>
        </div>`);
    return document.getElementById('appDialog');
}

/**
 * Shows the dialog and resolves when it is closed.
 * buttons: [{label, value}] - the last one is the primary (Enter) button.
 * input: {value, placeholder, selectEnd, validate(value) -> error string or undefined}
 * choices: [{label, value}] - shows a dropdown instead of a text box.
 * cancelText: null hides the Cancel button (for a purely informational dialog).
 * Resolves to the clicked button's value (or the trimmed input text / chosen value), or null if cancelled.
 */
function appDialog({ title, message = '', input = null, choices = null, buttons = [{ label: 'OK', value: true }], danger = false, cancelText = 'Cancel' }) {
    const el = ensureAppDialog();
    const modal = bootstrap.Modal.getOrCreateInstance(el);
    const form = el.querySelector('form');
    const inputEl = document.getElementById('appDialogInput');
    const errorEl = document.getElementById('appDialogError');
    const footer = document.getElementById('appDialogButtons');
    const messageEl = document.getElementById('appDialogMessage');
    const returnFocus = document.activeElement;

    document.getElementById('appDialogTitle').textContent = title;
    messageEl.textContent = message;
    messageEl.hidden = !message;
    document.getElementById('appDialogInputWrap').hidden = !input;
    inputEl.classList.remove('is-invalid');
    inputEl.value = input?.value || '';
    inputEl.placeholder = input?.placeholder || '';
    inputEl.setAttribute('aria-label', title);
    const selectEl = document.getElementById('appDialogSelect');
    selectEl.hidden = !choices;
    selectEl.setAttribute('aria-label', title);
    selectEl.replaceChildren(...(choices || []).map(c => new Option(c.label, c.value)));

    return new Promise(resolve => {
        let result = null;
        const finish = value => { result = value; modal.hide(); };

        const cancel = document.createElement('button');
        cancel.type = 'button';
        cancel.className = 'btn btn-surface btn-sm px-3';
        cancel.textContent = cancelText;
        cancel.hidden = cancelText === null;
        cancel.dataset.bsDismiss = 'modal';
        footer.replaceChildren(cancel);

        buttons.forEach((b, i) => {
            const primary = i === buttons.length - 1;
            const btn = document.createElement('button');
            btn.type = primary ? 'submit' : 'button';
            btn.className = `btn btn-sm px-3 ${primary ? (danger ? 'btn-danger' : 'btn-primary') : 'btn-surface'}`;
            btn.textContent = b.label;
            if (!primary) btn.onclick = () => finish(b.value);
            footer.append(btn);
        });

        form.onsubmit = e => {
            e.preventDefault();
            if (choices) return finish(selectEl.value);
            if (!input) return finish(buttons.at(-1).value);
            const value = inputEl.value.trim();
            const error = input.validate?.(value);
            if (error) {
                errorEl.textContent = error;
                inputEl.classList.add('is-invalid');
                inputEl.focus();
                return;
            }
            finish(value);
        };
        inputEl.oninput = () => inputEl.classList.remove('is-invalid');
        // A <select> doesn't trigger implicit form submission on Enter the way a text input does.
        selectEl.onkeydown = e => {
            if (e.key === 'Enter') { e.preventDefault(); form.requestSubmit(); }
        };

        el.addEventListener('shown.bs.modal', () => {
            if (choices) {
                selectEl.focus();
            } else if (input) {
                inputEl.focus();
                inputEl.setSelectionRange(0, input.selectEnd ?? inputEl.value.length);
            } else {
                // For destructive actions, a stray Enter should cancel rather than confirm.
                (danger ? cancel : footer.lastElementChild).focus();
            }
        }, { once: true });

        el.addEventListener('hidden.bs.modal', () => {
            // Bootstrap unlocks page scrolling on hide even if another modal (e.g. chat) is still open beneath.
            if (document.querySelector('.modal.show')) document.body.classList.add('modal-open');
            if (returnFocus?.isConnected) returnFocus.focus();
            resolve(result);
        }, { once: true });

        modal.show();
    });
}

function confirmDialog({ title, message, confirmText = 'OK', danger = false }) {
    return appDialog({ title, message, danger, buttons: [{ label: confirmText, value: true }] }).then(Boolean);
}

function promptDialog({ title, message, value, placeholder, selectEnd, validate, confirmText = 'OK' }) {
    return appDialog({ title, message, input: { value, placeholder, selectEnd, validate }, buttons: [{ label: confirmText, value: true }] });
}
