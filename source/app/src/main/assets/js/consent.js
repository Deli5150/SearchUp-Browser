// Press the "no" button where a consent platform offers one.
function () {
  const known = ['#onetrust-reject-all-handler', '#CybotCookiebotDialogBodyButtonDecline', '#didomi-notice-disagree-button',
    '.didomi-continue-without-agreeing', '.cky-btn-reject', '.cmplz-deny', '.osano-cm-denyAll', '.fc-cta-do-not-consent',
    '#truste-consent-required', '#cookiescript_reject', '.cc-deny', '[data-testid="uc-deny-all-button"]'];
  const roots = [document, ...[...document.querySelectorAll('#usercentrics-root')].map(e => e.shadowRoot).filter(Boolean)];
  for (const r of roots) for (const s of known) { const b = r.querySelector(s); if (b) { b.click(); return 'said-no'; } }
  return '';
}
