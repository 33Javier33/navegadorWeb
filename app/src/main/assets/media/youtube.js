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

  // El vídeo de la página, como lo guarda PulsoMusic. Durante un anuncio el reproductor habla del anuncio.
  function song() {
    var id = new URLSearchParams(location.search).get('v') ||
      (/^\/shorts\/([\w-]{11})/.exec(location.pathname) || [])[1] || '';
    var data = info();
    var known = data.id === id;
    var seconds = known && video && isFinite(video.duration) ? Math.round(video.duration) : 0;
    var minutes = Math.floor(seconds / 60);
    var clock = String(seconds % 60).padStart(2, '0');
    return {
      id: id,
      title: known ? data.title : document.title.replace(/ - YouTube$/, ''),
      artist: known ? data.artist : '',
      duration: !seconds ? '' : minutes < 60 ? minutes + ':' + clock
        : Math.floor(minutes / 60) + ':' + String(minutes % 60).padStart(2, '0') + ':' + clock
    };
  }

  // «Compartir» abre el menú de PulsoLink, que incluye PulsoMusic y PulsoMedia.
  function share(url, title) {
    var message = { share: url, title: title };
    var current = song();
    if (current.id && url.indexOf(current.id) > 0) {
      message.title = current.title || title;
      message.artist = current.artist;
      message.duration = current.duration;
    }
    window.PulsoMedia.postMessage(JSON.stringify(message));
  }

  function text(value) {
    if (!value) return '';
    return value.simpleText || value.content ||
      (value.runs || []).map(function (run) { return run.text; }).join('');
  }

  // Busca las canciones en la respuesta de YouTube, sin depender de dónde las ponga.
  function findTracks(node, tracks) {
    if (!node || typeof node !== 'object') return;
    var item = node.playlistPanelVideoRenderer || node.playlistVideoRenderer;
    if (item && item.videoId) {
      tracks.push([item.videoId, text(item.title), text(item.shortBylineText || item.longBylineText)]);
      return;
    }
    Object.keys(node).forEach(function (key) {
      if (key !== 'counterpart') findTracks(node[key], tracks);
    });
  }

  function findTitle(node) {
    if (!node || typeof node !== 'object') return '';
    if (node.playlist && node.playlist.contents && node.playlist.title) {
      return typeof node.playlist.title === 'string' ? node.playlist.title : text(node.playlist.title);
    }
    var keys = Object.keys(node);
    for (var i = 0; i < keys.length; i++) {
      var found = findTitle(node[keys[i]]);
      if (found) return found;
    }
    return '';
  }

  // Las canciones que se ven en la página, por si YouTube no responde.
  function visibleTracks(list) {
    var tracks = [];
    document.querySelectorAll('a[href*="/watch?"]').forEach(function (link) {
      var params = new URL(link.href).searchParams;
      if (params.get('list') !== list || !params.get('v')) return;
      var title = link.querySelector('h3,h4,[class*=headline],[class*=title]');
      if (title && title.textContent.trim()) tracks.push([params.get('v'), title.textContent.trim(), '']);
    });
    return tracks;
  }

  function sharePlaylist(list) {
    var title = '';
    var tracks = [];
    var abort = new AbortController();
    var timer = setTimeout(function () { abort.abort(); }, 8000);
    Promise.resolve().then(function () {
      var body = { context: window.ytcfg.get('INNERTUBE_CONTEXT'), playlistId: list };
      var current = new URLSearchParams(location.search);
      if (current.get('list') === list && current.get('v')) body.videoId = current.get('v');
      return fetch('/youtubei/v1/next?prettyPrint=false&key=' + window.ytcfg.get('INNERTUBE_API_KEY'), {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify(body),
        signal: abort.signal
      });
    }).then(function (response) { return response.json(); }).then(function (data) {
      title = findTitle(data);
      findTracks(data, tracks);
    }).catch(function () {}).then(function () {
      clearTimeout(timer);
      if (!tracks.length) tracks = visibleTracks(list);
      var seen = {};
      tracks = tracks.filter(function (track) {
        if (!track[1] || seen[track[0]]) return false;
        return (seen[track[0]] = true);
      });
      window.PulsoMedia.postMessage(JSON.stringify({
        share: 'https://www.youtube.com/playlist?list=' + encodeURIComponent(list),
        title: title || document.title.replace(/ - YouTube$/, ''),
        tracks: tracks.slice(0, 500)
      }));
    });
  }

  // La opción «Compartir playlist» de los menús, sea cual sea el elemento que use YouTube.
  window.addEventListener('click', function (event) {
    var list = new URLSearchParams(location.search).get('list');
    if (!list || !window.PulsoMedia) return;
    var node = event.target;
    for (var i = 0; node && node.textContent !== undefined && i < 6; i++, node = node.parentElement) {
      var label = node.textContent.trim();
      if (label.length > 60) return;
      if (!/^(compartir|share) (la |the )?(playlist|lista)/i.test(label)) continue;
      event.preventDefault();
      event.stopImmediatePropagation();
      var overlay = document.querySelector('bottom-sheet-overlay,.bottom-sheet-overlay,c3-overlay button,.c3-overlay');
      if (overlay) overlay.click();
      sharePlaylist(list);
      return;
    }
  }, true);

  window.addEventListener('click', function (event) {
    var button = event.target.closest && event.target.closest('button,a,[role=button],[aria-label]');
    if (!button || !window.PulsoMedia) return;
    var label = button.getAttribute('aria-label') || '';
    // En los menús «Compartir» puede ser de otro vídeo.
    if (!/^(compartir|share)/i.test(label.trim()) || button.closest('[role=menu],[role=dialog]')) return;
    var id = new URLSearchParams(location.search).get('v') ||
      (/^\/shorts\/([\w-]{11})/.exec(location.pathname) || [])[1];
    if (!id) return;
    event.preventDefault();
    event.stopImmediatePropagation();
    share('https://www.youtube.com/watch?v=' + id, document.title.replace(/ - YouTube$/, ''));
  }, true);

  // El navegador de Android no trae esta función, que YouTube usa para compartir cuando existe.
  if (!navigator.share) {
    navigator.share = function (data) {
      if (!data || !data.url || !window.PulsoMedia) return Promise.reject(new TypeError('url'));
      var url = new URL(data.url, location.href);
      var list = url.searchParams.get('list');
      if (list && !url.searchParams.get('v')) sharePlaylist(list);
      else share(url.href, data.title || document.title.replace(/ - YouTube$/, ''));
      return Promise.resolve();
    };
  }

  window.__pulsoMedia = function (action, value) {
    if (action === 'song') return song();
    if (action === 'stop') {
      active = false;
      last = '';
      if (video) video.pause();
      return;
    }
    if (action === 'playlist') {
      var list = new URLSearchParams(location.search).get('list');
      if (list) sharePlaylist(list);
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
