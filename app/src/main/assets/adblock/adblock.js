(function () {
  if (window.__pulsoAds) return;
  window.__pulsoAds = true;

  var youtube = /(^|\.)youtube(-nocookie)?\.com$/.test(location.hostname);

  // Espacios vacíos que dejan los anuncios. Una regla por selector: uno no válido no afecta al resto.
  var hidden = ['ins.adsbygoogle', '[id^="google_ads_iframe"]', '[id^="div-gpt-ad"]', '.taboola', '[id^="taboola-"]', '.OUTBRAIN'];
  if (youtube) {
    hidden = [
      'ad-slot-renderer', 'ytd-ad-slot-renderer', 'ytd-in-feed-ad-layout-renderer', 'ytd-companion-slot-renderer',
      'ytd-promoted-sparkles-web-renderer', 'ytd-promoted-video-renderer', 'ytd-display-ad-renderer',
      'ytm-promoted-sparkles-web-renderer', 'ytm-promoted-sparkles-text-search-renderer',
      'ytm-promoted-video-renderer', 'ytm-companion-ad-renderer', 'ytm-companion-slot',
      'ytm-rich-item-renderer:has(> ad-slot-renderer)', 'ytd-rich-item-renderer:has(ytd-ad-slot-renderer)',
      '#player-ads', '#masthead-ad', '.ytp-ad-overlay-container', '.ytp-ad-image-overlay'
    ];
  }
  try {
    var sheet = new CSSStyleSheet();
    hidden.forEach(function (selector) {
      try { sheet.insertRule(selector + '{display:none!important}', sheet.cssRules.length); } catch (e) {}
    });
    document.adoptedStyleSheets = document.adoptedStyleSheets.concat(sheet);
  } catch (e) {}

  if (!youtube) return;

  // YouTube envía los anuncios dentro de los datos del vídeo: se quitan antes de que los lea.
  var AD_KEYS = ['adPlacements', 'adSlots', 'playerAds', 'adBreakHeartbeatParams'];

  function prune(data) {
    if (!data || typeof data !== 'object') return data;
    try {
      (Array.isArray(data) ? data : [data]).forEach(function (item) {
        if (!item || typeof item !== 'object') return;
        [item, item.playerResponse].forEach(function (response) {
          if (!response || typeof response !== 'object') return;
          AD_KEYS.forEach(function (key) { if (key in response) delete response[key]; });
        });
        if (Array.isArray(item.entries)) { // Shorts
          item.entries = item.entries.filter(function (entry) {
            var watch = entry && entry.command && entry.command.reelWatchEndpoint;
            return !(watch && watch.adClientParams && watch.adClientParams.isAd);
          });
        }
      });
    } catch (e) {}
    return data;
  }

  var parse = JSON.parse;
  JSON.parse = function () { return prune(parse.apply(this, arguments)); };

  var json = Response.prototype.json;
  Response.prototype.json = function () { return json.apply(this, arguments).then(prune); };

  var initial = prune(window.ytInitialPlayerResponse);
  try {
    Object.defineProperty(window, 'ytInitialPlayerResponse', {
      configurable: true,
      get: function () { return initial; },
      set: function (value) { initial = prune(value); }
    });
  } catch (e) {}

  // Si aun así aparece un anuncio, lo salta.
  setInterval(function () {
    var player = document.querySelector('.html5-video-player.ad-showing, .html5-video-player.ad-interrupting');
    if (!player) return;
    var skip = player.querySelector('.ytp-ad-skip-button, .ytp-ad-skip-button-modern, .ytp-skip-ad-button');
    if (skip) skip.click();
    var video = player.querySelector('video');
    if (video && isFinite(video.duration) && video.duration > 0 && video.currentTime < video.duration - 0.1) {
      video.currentTime = video.duration;
    }
  }, 400);
})();
