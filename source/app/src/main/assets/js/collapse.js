// Puts the ad sheet back if the page replaced its own, and closes the gaps stopped frames and pictures leave behind.
function (list) {
  if (window.__mb_dress) window.__mb_dress();
  const gone = new Set(JSON.parse(list));
  if (gone.size) for (const e of document.querySelectorAll('iframe[src],img[src]')) if (gone.has(e.src)) e.style.setProperty('display', 'none', 'important');
  return window.__mb_shield ? '1' : '';
}
