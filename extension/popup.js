import { DEFAULTS, screen, settings } from './shared.js';

const $ = id => document.getElementById(id);

async function show() {
  const s = await settings();
  $('site').value = s.site;
  $('window').checked = s.window;
  $('recent').hidden = !s.recent.length;
  $('list').replaceChildren(...s.recent.map(name => {
    const li = document.createElement('li');
    const b = document.createElement('button');
    b.type = 'button'; b.textContent = name;
    b.onclick = () => screen(name).then(() => window.close());
    li.append(b);
    return li;
  }));
}

$('f').onsubmit = e => { e.preventDefault(); const q = $('q').value; if (q.trim()) screen(q).then(() => window.close()); };
$('clear').onclick = () => chrome.storage.local.set({ recent: [] }).then(show);
$('site').onchange = () => chrome.storage.sync.set({ site: $('site').value.trim() || DEFAULTS.site }).then(show);
$('window').onchange = () => chrome.storage.sync.set({ window: $('window').checked });
show();
