(function () {
  // Solo la página principal, no los vídeos de YouTube incrustados en otras webs.
  if (window !== window.top || window.__pulsoMedia) return;

  var active = false;
  var last = '';
  var video = null;

  // Mientras suena, YouTube no se entera de que la app pasó a segundo plano y no se pausa.
  ['visibilityState', 'hidden'].forEach(function (name) {
    var original = Object.getOwnPropertyDescriptor(Document.prototype, name);
    if (!original) return;
    Object.defineProperty(document, name, {
      configurable: true,
      get: function () {
        return active ? (name === 'hidden' ? false : 'visible') : original.get.call(document);
      }
    });
  });
  document.addEventListener('visibilitychange', function (event) {
    if (active) event.stopImmediatePropagation();
  }, true);

  function player() {
    return document.getElementById('movie_player') || document.querySelector('.html5-video-player');
  }

  function info() {
    var data = {};
    try { data = player().getVideoData() || {}; } catch (e) {}
    return {
      id: data.video_id || new URLSearchParams(location.search).get('v') || '',
      title: data.title || document.title.replace(/ - YouTube$/, ''),
      artist: data.author || ''
    };
  }

  function report(force) {
    if (!video || !window.PulsoMedia) return;
    // Las vistas previas sin sonido de la portada no cuentan.
    var playing = !video.paused && !video.ended && !video.muted;
    if (playing) active = true;
    if (!active) return;
    var state = info();
    state.playing = playing;
    state.duration = isFinite(video.duration) ? video.duration : 0;
    var key = JSON.stringify(state);
    if (!force && key === last) return;
    last = key;
    state.position = video.currentTime || 0;
    window.PulsoMedia.postMessage(JSON.stringify(state));
  }

  ['play', 'playing', 'pause', 'ended', 'volumechange', 'durationchange', 'seeked'].forEach(function (name) {
    document.addEventListener(name, function (event) {
      var target = event.target;
      if (!target || target.tagName !== 'VIDEO') return;
      if (target !== video) {
        if (target.paused || target.muted) return;
        video = target;
      }
      report(name === 'playing' || name === 'seeked');
    }, true);
  });

  setInterval(function () {
    if (!active) return;
    // Evita el «¿Sigues ahí?» de YouTube mientras se escucha con el teléfono bloqueado.
    window._lact = Date.now();
    report(false);
  }, 2000);

  function skip() {
    var before = info().id;
    try { player().nextVideo(); } catch (e) {}
    setTimeout(function () {
      if (info().id !== before) return;
      // Sin lista de reproducción: el primer vídeo recomendado.
      var links = document.querySelectorAll('a[href*="/watch?v="]');
      for (var i = 0; i < links.length; i++) {
        if (new URL(links[i].href).searchParams.get('v') !== before) {
          links[i].click();
          return;
        }
      }
    }, 1500);
  }

  window.__pulsoMedia = function (action, value) {
    if (action === 'stop') {
      active = false;
      last = '';
      if (video) video.pause();
      return;
    }
    if (!video) return;
    if (action === 'play') video.play();
    if (action === 'pause') video.pause();
    if (action === 'seek') video.currentTime = value;
    if (action === 'next') skip();
    if (action === 'previous') {
      if (video.currentTime < 5 && /[?&]list=/.test(location.search)) {
        try { player().previousVideo(); } catch (e) {}
      } else {
        video.currentTime = 0;
      }
    }
  };
})();
