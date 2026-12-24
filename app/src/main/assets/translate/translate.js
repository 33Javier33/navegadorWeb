(function () {
  if (window.__pulsoTranslate) return;
  var SKIP = 'script,style,noscript,code,pre,textarea,svg,kbd,samp,[translate=no],.notranslate,[contenteditable=""],[contenteditable=true],#eruda';
  var done = new Map(); // nodo de texto -> { original, translated }
  var sent = new Map(); // número -> { node, text }
  var next = 1;
  var active = true;

  function pending(node) {
    var text = node.nodeValue;
    if (!/\p{L}{2}/u.test(text)) return false;
    var known = done.get(node);
    if (known && (known.translated === text || known.original === text)) return false;
    var parent = node.parentElement;
    return !!parent && !parent.closest(SKIP);
  }

  function near(node) {
    var box = node.parentElement.getBoundingClientRect();
    return box.bottom > -200 && box.top < innerHeight + 600;
  }

  window.__pulsoTranslate = {
    sample: function () {
      return { lang: document.documentElement.lang || '', text: document.body ? document.body.innerText.slice(0, 3000) : '' };
    },
    // Entrega textos sin traducir, primero los que están a la vista.
    collect: function (limit) {
      active = true;
      sent.clear();
      if (!document.body) return [];
      done.forEach(function (_, node) { if (!node.isConnected) done.delete(node); });
      var walker = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT);
      var visible = [], rest = [];
      while (walker.nextNode() && visible.length < limit) {
        var node = walker.currentNode;
        if (!pending(node)) continue;
        if (near(node)) visible.push(node);
        else if (rest.length < limit) rest.push(node);
      }
      return visible.concat(rest).slice(0, limit).map(function (node) {
        var id = next++;
        sent.set(id, { node: node, text: node.nodeValue });
        return [id, node.nodeValue.trim().slice(0, 4000)];
      });
    },
    apply: function (results) {
      if (!active) return;
      results.forEach(function (result) {
        var item = sent.get(result[0]);
        if (!item || item.node.nodeValue !== item.text) return;
        var text = result[1] === null ? item.text
          : /^\s*/.exec(item.text)[0] + result[1] + /\s*$/.exec(item.text)[0];
        done.set(item.node, { original: item.text, translated: text });
        item.node.nodeValue = text;
      });
      sent.clear();
    },
    restore: function () {
      active = false;
      done.forEach(function (item, node) {
        if (node.nodeValue === item.translated) node.nodeValue = item.original;
      });
      done.clear();
      sent.clear();
    }
  };
})();
