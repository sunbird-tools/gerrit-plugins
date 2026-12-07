// The change page resets its Markdown toggle to off on every change it opens.
function findAll(root, tag, out = []) {
  for (const el of root.querySelectorAll('*')) {
    if (el.localName === tag) out.push(el);
    if (el.shadowRoot) findAll(el.shadowRoot, tag, out);
  }
  return out;
}

function renderMarkdown(tries = 20) {
  const boxes = findAll(document, 'gr-editable-content');
  if (boxes.length === 0) {
    if (tries > 0) setTimeout(() => renderMarkdown(tries - 1), 100);
    return;
  }
  for (const box of boxes) if (!box.markdown) box.toggleMarkdown();
}

window.Gerrit.install(plugin => {
  plugin.on('showchange', () => renderMarkdown());
});
