(function (show) {
  if (!window.eruda) return 'missing';
  try {
    if (!document.documentElement) return 'early';
    if (!eruda._isInit) {
      // Algunas webs exigen "Trusted Types" y bloquearían la interfaz del inspector.
      try {
        if (window.trustedTypes && !trustedTypes.defaultPolicy) {
          trustedTypes.createPolicy('default', { createHTML: function (s) { return s; } });
        }
      } catch (e) {}
      eruda.init({
        useShadowDom: true,
        tool: ['console', 'elements', 'network', 'resources', 'sources', 'info', 'snippets'],
        defaults: { theme: 'Dark', displaySize: 55, transparency: 1 }
      });
      // Si la web prohíbe los estilos en línea, se aplican como hojas de estilo construidas.
      var root = eruda._shadowRoot;
      var adopt = function () {
        root.querySelectorAll('style').forEach(function (style) {
          if (style.sheet || style.__adopted) return;
          style.__adopted = true;
          var face = /@font-face\s*\{[^}]*?font-family:\s*['"]?([\w-]+)[^}]*?base64,([^'")]+)[^}]*\}/g;
          var css = style.textContent.replace(face, function (rule, name, data) {
            var bytes = Uint8Array.from(atob(data), function (c) { return c.charCodeAt(0); });
            document.fonts.add(new FontFace(name, bytes.buffer));
            return '';
          });
          var sheet = new CSSStyleSheet();
          sheet.replaceSync(css);
          root.adoptedStyleSheets = root.adoptedStyleSheets.concat(sheet);
        });
        root.querySelectorAll('[style]').forEach(function (element) {
          var inline = element.getAttribute('style');
          if (inline && !element.style.length) element.style.cssText = inline;
        });
      };
      if (root && 'adoptedStyleSheets' in root) {
        adopt();
        new MutationObserver(adopt).observe(root, { childList: true, subtree: true });
        eruda.position({ x: innerWidth - 50, y: innerHeight - 50 });
      }
    }
    if (show) eruda.show('elements').show();
    return 'ok';
  } catch (e) {
    return 'error: ' + e;
  }
})
