// Entrega a PulsoLink los archivos que crea la propia página («Guardar», «Exportar PDF»…).
// No están en internet: existen solo dentro de ella, así que hay que leerlos desde aquí.
(function () {
  var app = window.PulsoArchivos;
  if (!app || window.__pulsoFiles) return;

  var CHUNK = 768 * 1024; // múltiplo de 3: cada trozo en base64 queda completo
  var KEEP = 15000;       // muchas páginas borran el archivo apenas pulsan el enlace
  var blobs = new Map(), names = new Map(), sending = new Map();

  var create = URL.createObjectURL, revoke = URL.revokeObjectURL;
  URL.createObjectURL = function (object) {
    var url = create.apply(URL, arguments);
    if (object instanceof Blob) blobs.set(url, object);
    return url;
  };
  URL.revokeObjectURL = function (url) {
    setTimeout(function () { blobs.delete(url); }, KEEP);
    return revoke.apply(URL, arguments);
  };

  // El nombre solo está en el enlace: Android no lo recibe
  function remember(el) {
    var link = el && el.closest && el.closest('a[download]');
    if (!link || !/^(blob|data):/i.test(link.href)) return;
    var url = link.href;
    names.set(url, link.download);
    setTimeout(function () { names.delete(url); }, KEEP);
  }
  window.addEventListener('click', function (e) { remember(e.composedPath()[0]); }, true);
  ['click', 'dispatchEvent'].forEach(function (name) { // enlaces que no están puestos en la página
    var original = HTMLAnchorElement.prototype[name];
    HTMLAnchorElement.prototype[name] = function (event) {
      if (name === 'click' || (event && event.type === 'click')) remember(this);
      return original.apply(this, arguments);
    };
  });

  function decode(url) {
    var comma = url.indexOf(','), head = url.slice(5, comma), body = url.slice(comma + 1);
    var type = head.replace(/;base64$/i, '');
    if (type === head) return new Blob([decodeURIComponent(body)], { type: type });
    var text = atob(decodeURIComponent(body)), bytes = new Uint8Array(text.length);
    for (var i = 0; i < text.length; i++) bytes[i] = text.charCodeAt(i);
    return new Blob([bytes], { type: type });
  }

  function post(id, message) {
    message.id = id;
    app.postMessage(JSON.stringify(message));
  }

  function send(id, url, blob) {
    var position = 0;
    function next() {
      if (position >= blob.size) {
        sending.delete(id);
        return post(id, { type: 'end' });
      }
      var reader = new FileReader();
      reader.onload = function () {
        position += CHUNK;
        post(id, { type: 'data', data: reader.result.slice(reader.result.indexOf(',') + 1) });
      };
      reader.onerror = function () { post(id, { type: 'error' }); };
      reader.readAsDataURL(blob.slice(position, position + CHUNK));
    }
    sending.set(id, next);
    post(id, { type: 'start', name: names.get(url) || '', mime: blob.type, size: blob.size });
  }
  // PulsoLink pide cada trozo cuando ya guardó el anterior
  app.addEventListener('message', function (e) {
    var next = sending.get(e.data);
    if (next) next();
  });

  function ask(id, url) {
    if (blobs.has(url)) return send(id, url, blobs.get(url)), true;
    // El archivo puede ser de un marco de la página
    [].forEach.call(window.frames, function (frame) { frame.postMessage({ __pulsoFile: url, id: id }, '*'); });
    return false;
  }
  window.addEventListener('message', function (e) {
    var data = e.data;
    if (!data || typeof data.__pulsoFile !== 'string' || e.source !== window.parent || window.parent === window) return;
    e.stopImmediatePropagation();
    ask(data.id, data.__pulsoFile);
  }, true);

  window.__pulsoFiles = function (id, url) {
    try {
      if (/^data:/i.test(url)) return send(id, url, decode(url));
      if (ask(id, url)) return;
      fetch(url).then(function (r) { return r.blob(); }).then(function (blob) { send(id, url, blob); }).catch(function () {});
    } catch (e) {
      post(id, { type: 'error' });
    }
  };
})();
