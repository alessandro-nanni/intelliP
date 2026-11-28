// Injected into misode (misode.github.io) by intelliP's MisodePanel after each page load.
// misode keeps the open JSON in its output panel (an Ace editor, or a plain textarea with highlighting off). Pasting
// into that panel and leaving it is misode's own import, so the IDE sends text the same way, and polls the panel to
// see misode's edits. Messages go to Java through JCEF's window.cefQuery.
(function (theme) {
    // misode reads its theme on start, so matching the IDE's theme reloads the page once.
    try {
        if (localStorage.getItem('theme') !== theme) {
            localStorage.setItem('theme', theme);
            location.reload();
            return;
        }
    } catch (e) {
        // No storage: keep misode's own theme.
    }
    if (window.__intellip) {
        return;
    }

    function send(type, text) {
        window.cefQuery({
            request: JSON.stringify({type: type, text: text}),
            persistent: false,
            onSuccess: function () {},
            onFailure: function () {}
        });
    }

    function ace() {
        var element = document.getElementById('editor');
        return element && element.env && element.env.editor;
    }

    function textarea() {
        return document.querySelector('textarea.source');
    }

    function read() {
        var editor = ace();
        if (editor) {
            return editor.getSession().getValue();
        }
        var area = textarea();
        return area ? area.value : null;
    }

    // The IDE's editor is the output: hide misode's own output panel and its buttons.
    var style = document.createElement('style');
    style.textContent = '.popup-source, .action-code, .action-copy, .action-download { display: none !important; }';
    document.head.appendChild(style);

    var initialPath = location.pathname;
    var last = null;
    var readyPath = null;

    window.__intellip = {
        setText: function (text) {
            var editor = ace();
            if (editor) {
                editor.getSession().setValue(text);
                last = editor.getSession().getValue();
                editor._signal('blur', {});
                return;
            }
            var area = textarea();
            if (area) {
                area.value = text;
                last = text;
                area.dispatchEvent(new FocusEvent('blur'));
            }
        },
        setTheme: function (next) {
            if (localStorage.getItem('theme') !== next) {
                localStorage.setItem('theme', next);
                location.reload();
            }
        }
    };

    setInterval(function () {
        if (readyPath !== null && location.pathname !== readyPath) {
            // The user opened another generator inside misode: its JSON is not this file's.
            readyPath = null;
            last = null;
            send('left', location.href);
            return;
        }
        var value = read();
        if (value === null || value === '') {
            return;
        }
        if (readyPath === null) {
            if (last === null && location.pathname === initialPath) {
                readyPath = location.pathname;
                last = value;
                send('ready', value);
            }
            return;
        }
        if (value !== last) {
            last = value;
            send('changed', value);
        }
    }, 150);

})('%THEME%');
