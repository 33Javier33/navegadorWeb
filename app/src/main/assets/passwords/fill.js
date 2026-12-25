function (login) {
  var site = location.host.replace(/^www\./, '');
  if (location.protocol !== 'https:' || site !== login.site) return 'site';

  function visible(el) { return el.getClientRects().length > 0; }
  function put(el, value) {
    // Con el «setter» original, para que React y similares noten el cambio
    Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value').set.call(el, value);
    el.dispatchEvent(new Event('input', { bubbles: true }));
    el.dispatchEvent(new Event('change', { bubbles: true }));
  }
  function isUser(el) {
    return /^(text|email|tel)$/.test(el.type) && visible(el) && !el.readOnly && !el.disabled &&
      !/one-time-code|cc-/.test(el.autocomplete || '');
  }

  var active = document.activeElement;
  var all = [].slice.call(((active && active.form) || document).querySelectorAll('input'));
  var secret = all.filter(function (el) { return el.type === 'password' && visible(el) && el.autocomplete !== 'new-password'; })[0];
  if (!secret) {
    all = [].slice.call(document.querySelectorAll('input'));
    secret = all.filter(function (el) { return el.type === 'password' && visible(el); })[0];
  }
  // Solo el usuario del mismo formulario: una página puede tener también el de registrarse
  if (secret && secret.form) all = [].slice.call(secret.form.querySelectorAll('input'));
  var users = (secret ? all.slice(0, all.indexOf(secret)) : all).filter(isUser);
  var user = users.filter(function (el) { return /username|email/.test(el.autocomplete || '') || el.type === 'email'; }).pop() ||
    (secret ? users.pop() : null);
  if (user && login.user) put(user, login.user);
  if (secret) put(secret, login.password);
  return secret || user ? 'ok' : 'none';
}
