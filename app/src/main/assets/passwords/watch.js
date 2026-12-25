// Avisa a PulsoLink cuando se escribe o se envía un inicio de sesión en esta página.
(function () {
  var app = window.PulsoClaves;
  if (!app || window.top !== window || location.protocol !== 'https:') return;

  // Códigos de tarjetas y de un solo uso no son contraseñas para guardar
  var OTHER = /cc-|one-time-code/, OTHER_NAME = /cvv|cvc|csc|otp|card/i;
  var secrets = new WeakSet(); // también las que «mostrar contraseña» convirtió en texto
  var lastUser = '', watching = 0;

  function send(message) { app.postMessage(JSON.stringify(message)); }
  function visible(el) { return el.getClientRects().length > 0; }
  function isSecret(el) {
    if (!(el instanceof HTMLInputElement)) return false;
    if (el.type === 'password') secrets.add(el);
    return secrets.has(el) && !OTHER.test(el.autocomplete || '') && !OTHER_NAME.test(el.name + ' ' + el.id);
  }
  function isUser(el) {
    return el instanceof HTMLInputElement && !secrets.has(el) && /^(text|email|tel)$/.test(el.type);
  }
  function inputs(scope) { return [].slice.call(scope.querySelectorAll('input')); }
  function hint(el) { return /username|email/.test(el.autocomplete || '') || el.type === 'email'; }

  function read(from) {
    var scope = (from && (from instanceof HTMLFormElement ? from : from.form)) || document;
    var all = inputs(scope);
    var typed = all.filter(function (el) { return isSecret(el) && el.value; });
    if (!typed.length) return null;
    // Una sola: iniciar sesión. Nueva y repetida: la primera. Actual y nueva(s): la segunda.
    var secret = typed.length > 1 && typed[0].value !== typed[1].value ? typed[1] : typed[0];
    var before = all.slice(0, all.indexOf(typed[0])).filter(function (el) { return isUser(el) && el.value; });
    var user = before.filter(hint).pop() || before.filter(visible).pop() || before.pop();
    return { type: 'try', user: user ? user.value : lastUser, password: secret.value };
  }

  function attempt(from) {
    var login = read(from);
    if (!login) return;
    send(login);
    // Páginas que entran sin recargar: el formulario desaparece
    var run = ++watching, tries = 0;
    (function check() {
      if (run !== watching || ++tries > 40) return;
      if (!inputs(document).some(function (el) { return isSecret(el) && visible(el); })) return send({ type: 'done' });
      setTimeout(check, 400);
    })();
  }

  document.addEventListener('submit', function (e) { attempt(e.target); }, true);
  document.addEventListener('keydown', function (e) { if (e.key === 'Enter' && isSecret(e.target)) attempt(e.target); }, true);
  document.addEventListener('click', function (e) {
    var button = e.target.closest && e.target.closest('button,input[type=submit],input[type=button],[role=button]');
    if (button) attempt(button.form || null);
  }, true);
  document.addEventListener('change', function (e) {
    // En algunos sitios el usuario va en una pantalla y la contraseña en la siguiente
    if (isUser(e.target) && hint(e.target)) lastUser = e.target.value;
  }, true);
  document.addEventListener('focusin', function (e) {
    var el = e.target;
    var login = isSecret(el) || (isUser(el) && (hint(el) ||
      inputs(el.form || document).some(function (x) { return isSecret(x) && visible(x); })));
    if (login) send({ type: 'focus' });
  }, true);
})();
