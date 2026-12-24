(function (show) {
  var ES = {
    "Settings": "Ajustes",
    "Border All": "Bordes",
    "Refresh Page": "Recargar página",
    "Search Text": "Buscar texto",
    "Edit Page": "Editar página",
    "Fit Screen": "Ajustar a pantalla",
    "Add color borders to all elements": "Dibuja bordes de color en todos los elementos",
    "Add timestamp to url and refresh": "Añade la hora a la dirección y recarga",
    "Highlight given text on page": "Resalta un texto en la página",
    "Toggle body contentEditable": "Permite editar el texto de la página",
    "Scale down the whole page to fit screen": "Reduce la página para que quepa en la pantalla",
    "Location": "Dirección",
    "User Agent": "Agente de usuario",
    "Device": "Dispositivo",
    "System": "Sistema",
    "Sponsor this Project": "Apoyar este proyecto",
    "About": "Acerca de",
    "Local Storage": "Almacenamiento local",
    "Session Storage": "Almacenamiento de sesión",
    "Cookie": "Cookies",
    "Stylesheet": "Hojas de estilo",
    "Iframe": "Marcos",
    "Image": "Imágenes",
    "Script": "Scripts",
    "Key": "Clave",
    "Value": "Valor",
    "Empty": "Vacío",
    "Name": "Nombre",
    "Method": "Método",
    "Status": "Estado",
    "Type": "Tipo",
    "Size": "Tamaño",
    "Time": "Tiempo",
    "All": "Todo",
    "Warning": "Avisos",
    "Error": "Errores",
    "Cancel": "Cancelar",
    "Execute": "Ejecutar",
    "Console": "Consola",
    "Elements": "Elementos",
    "Resources": "Recursos",
    "Sources": "Código",
    "Theme": "Tema",
    "Transparency": "Transparencia",
    "Display Size": "Tamaño del panel",
    "Max Log Number": "Máximo de mensajes",
    "Remember Entry Button Position": "Recordar posición del botón",
    "Restore defaults and reload": "Restaurar valores y recargar",
    "Attributes": "Atributos",
    "Styles": "Estilos",
    "Computed Style": "Estilo calculado",
    "Event Listeners": "Eventos",
    "Text Content": "Texto",
    "Asynchronous Rendering": "Dibujado asíncrono",
    "Enable JavaScript Execution": "Permitir ejecutar JavaScript",
    "Catch Global Errors": "Capturar errores globales",
    "Override Console": "Capturar la consola",
    "Auto Display If Error Occurs": "Abrir si ocurre un error",
    "Display Extra Information": "Mostrar información adicional",
    "Display Unenumerable Properties": "Mostrar propiedades no enumerables",
    "Access Getter Value": "Leer valores calculados",
    "Lazy Evaluation": "Evaluación diferida",
    "Catch Event Listeners": "Capturar eventos",
    "Hide Eruda Setting": "Ocultar estos ajustes",
    "Auto Refresh Elements": "Actualizar elementos",
    "Show Line Numbers": "Mostrar números de línea",
    "console": "consola",
    "elements": "elementos",
    "network": "red",
    "resources": "recursos",
    "sources": "código",
    "snippets": "utilidades",
    "settings": "ajustes"
  };
  // Solo etiquetas del panel, nunca el contenido de la página inspeccionada.
  var LABELS = '.luna-tab-title,.eruda-title,.eruda-name,.eruda-description,.eruda-level,.eruda-button,.eruda-link-list,.eruda-image-list,.luna-data-grid-header,.luna-data-grid-sortable,.luna-setting-control,.luna-setting-description,.luna-setting-title,.luna-setting-item-title';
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
      var translate = function () {
        root.querySelectorAll(LABELS).forEach(function (label) {
          var walker = document.createTreeWalker(label, NodeFilter.SHOW_TEXT);
          while (walker.nextNode()) {
            var node = walker.currentNode;
            var text = node.nodeValue.trim();
            if (Object.prototype.hasOwnProperty.call(ES, text) && !node.parentElement.closest('.luna-data-grid-node')) {
              node.nodeValue = node.nodeValue.replace(text, ES[text]);
            }
          }
        });
      };
      if (root && 'adoptedStyleSheets' in root) {
        adopt();
        translate();
        new MutationObserver(function () { adopt(); translate(); }).observe(root, { childList: true, subtree: true });
        eruda.position({ x: innerWidth - 50, y: innerHeight - 50 });
      }
    }
    if (show) eruda.show('elements').show();
    return 'ok';
  } catch (e) {
    return 'error: ' + e;
  }
})
