// What the page says about itself, for installing it. Everything returned is untrusted page data.
function () {
  const m = n => (document.querySelector('meta[name="' + n + '"],meta[property="' + n + '"]') || {}).content || null;
  const f = document.querySelector('link[rel~="manifest"]');
  return JSON.stringify({
    manifest: f ? f.href : null,
    name: m('application-name') || m('apple-mobile-web-app-title') || m('og:site_name'),
    icons: [...document.querySelectorAll('link[rel~="icon"],link[rel^="apple-touch-icon"]')].slice(0, 20).map(l => {
      const c = document.createElement('link'); c.rel = l.rel; c.href = l.href; if (l.type) c.type = l.type; if (l.sizes.length) c.setAttribute('sizes', l.sizes.value); return c.outerHTML; }).filter(s => s.length < 2000).join('')
  });
}
