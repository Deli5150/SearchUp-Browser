// Constructed stylesheets are used because a page's own CSP would reject an injected <style>.
function (slot, css) {
  const key = '__mb_' + slot;
  let s = window[key];
  if (!s || !document.adoptedStyleSheets.includes(s)) {
    if (!css) return;
    s = new CSSStyleSheet();
    Object.defineProperty(window, key, { value: s, configurable: true, writable: true });
    document.adoptedStyleSheets = [...document.adoptedStyleSheets, s];
  }
  s.replaceSync(css);
}
