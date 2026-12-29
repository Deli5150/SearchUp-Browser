// Stands in for Google's video ad kit: says at once that there are no ads, so players go straight to the video.
(() => {
  if (window.google && window.google.ima && window.google.ima.VERSION) return;
  const nil = function () {};
  class Bus { constructor() { this.l = new Map(); } addEventListener(t, f, o, c) { for (const x of [].concat(t)) { if (!this.l.has(x)) this.l.set(x, []); this.l.get(x).push(c ? f.bind(c) : f); } } removeEventListener(t) { this.l.delete(t); } emit(t, e) { for (const f of this.l.get(t) || []) try { f(e); } catch (x) { console.error(x); } } }
  const soft = (o = {}) => new Proxy(o, { get: (t, k) => k in t || typeof k === 'symbol' || k === 'then' ? t[k] : nil });
  class AdError { constructor(m) { this.m = m; } getErrorCode() { return 1009; } getVastErrorCode() { return 303; } getMessage() { return 'No ads'; } getInnerError() { return null; } getType() { return 'adLoadError'; } toString() { return 'AdError 1009'; } }
  class AdErrorEvent { constructor() { this.type = 'adError'; } getError() { return new AdError(); } getUserRequestContext() { return this.c || {}; } }
  AdErrorEvent.Type = { AD_ERROR: 'adError' };
  class AdsLoader extends Bus { requestAds(r, c) { const e = new AdErrorEvent(); e.c = c; setTimeout(() => this.emit('adError', e), 1); } contentComplete() {} destroy() {} getSettings() { return settings; } getVersion() { return '3.0'; } }
  class AdDisplayContainer { initialize() {} destroy() {} }
  class AdsRequest { setAdWillAutoPlay() {} setAdWillPlayMuted() {} setContinuousPlayback() {} }
  class AdsManagerLoadedEvent {} AdsManagerLoadedEvent.Type = { ADS_MANAGER_LOADED: 'adsManagerLoaded' };
  const settings = soft(); const names = k => new Proxy({}, { get: (t, p) => typeof p === 'symbol' ? undefined : String(p).toLowerCase().replace(/_(.)/g, (m, c) => c.toUpperCase()) });
  class AdEvent {} AdEvent.Type = names();
  const ima = { VERSION: '3.0', settings, AdError, AdErrorEvent, AdsLoader, AdDisplayContainer, AdsRequest, AdsManagerLoadedEvent, AdEvent, ViewMode: { FULLSCREEN: 'fullscreen', NORMAL: 'normal' }, UiElements: { AD_ATTRIBUTION: 'adAttribution', COUNTDOWN: 'countdown' }, AdsRenderingSettings: class {}, ImaSdkSettings: Object.assign(class { constructor() { return soft(); } }, { VpaidMode: { DISABLED: 0, ENABLED: 1, INSECURE: 2 }, CompanionBackfillMode: {} }), CompanionAdSelectionSettings: class {}, OmidAccessMode: {}, OmidVerificationVendor: {} };
  window.google = Object.assign(window.google || {}, { ima });
})();
