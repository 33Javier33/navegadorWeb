package com.obscura.browser

import android.net.Uri

object HomePage {

    const val BASE_URL = "https://obscura.home/"

    /** Link on the home page that opens the full bookmark list. */
    const val ALL_BOOKMARKS = "obscura:bookmarks"

    /** Bookmarks shown on the home page; the rest are in the full list. */
    private const val MAX_BOOKMARKS = 6

    val defaultLinks = listOf(
        QuickLink("Wikipedia", "https://es.wikipedia.org/"),
        QuickLink("GitHub", "https://github.com/"),
        QuickLink("Reddit", "https://www.reddit.com/"),
        QuickLink("YouTube", "https://m.youtube.com/"),
        QuickLink("HN", "https://news.ycombinator.com/"),
        QuickLink("Obscura", "https://obscura.sh/"),
    )

    fun html(engine: SearchEngine, quickLinks: List<QuickLink>, bookmarks: List<PageEntry>, brand: String, logo: String): String {
        val tiles = quickLinks.joinToString("") { link ->
            """<a class="tile" href="${escape(link.url)}"><span class="mono">${escape(monogram(link.label))}</span>${escape(link.label)}</a>"""
        }
        val bookmarksBlock = if (bookmarks.isEmpty()) "" else """
            <div class="section">
              <div class="head"><h2>Marcadores</h2><a href="$ALL_BOOKMARKS">Ver todos (${bookmarks.size})</a></div>
              <div class="cards">${bookmarks.take(MAX_BOOKMARKS).joinToString("") { card(it) }}</div>
            </div>
        """
        return TEMPLATE
            .replace("__ACTION__", escape(engine.actionUrl))
            .replace("__PARAM__", escape(engine.queryParam))
            .replace("__ENGINE__", escape(engine.label))
            .replace("__TILES__", tiles)
            .replace("__BOOKMARKS__", bookmarksBlock)
            .replace("__BRAND__", escape(brand))
            .replace("__LOGO__", logo)
    }

    fun errorHtml(url: String, title: String, detail: String, retryLabel: String): String = """
        <!doctype html><html><head><meta charset="utf-8">
        <meta name="viewport" content="width=device-width, initial-scale=1">
        <style>
        body{margin:0;min-height:100vh;display:flex;flex-direction:column;align-items:center;justify-content:center;
        background:radial-gradient(120% 70% at 50% -10%, #1B1526 0%, #0B0C10 55%, #08090B 100%);
        color:#ECEDEF;font-family:-apple-system,BlinkMacSystemFont,'Segoe UI',Roboto,sans-serif;padding:32px;text-align:center}
        .ring{width:54px;height:54px;border-radius:18px;border:2px solid #8C7BFF;opacity:.85;display:flex;
        align-items:center;justify-content:center;font-size:24px;color:#8C7BFF;margin-bottom:22px}
        h1{font-size:18px;font-weight:600;margin:0 0 8px}
        p{color:#868D98;font-size:13px;line-height:1.6;margin:0 0 6px;max-width:420px}
        code{color:#5F6672;font-size:11px;word-break:break-all}
        a{display:inline-block;margin-top:20px;padding:11px 26px;border-radius:22px;background:#8C7BFF;
        color:#0A0912;text-decoration:none;font-size:13px;font-weight:600}
        </style></head><body>
        <div class="ring">!</div>
        <h1>${escape(title)}</h1>
        <p>${escape(detail)}</p>
        <p><code>${escape(url)}</code></p>
        <a href="obscura:retry">${escape(retryLabel)}</a>
        </body></html>
    """.trimIndent()

    /** A bookmark: the title on top, and below it the site with its initial in its own color. */
    private fun card(entry: PageEntry): String {
        val site = Uri.parse(entry.url).host.orEmpty().removePrefix("www.").removePrefix("m.").ifBlank { entry.url }
        // "Video - YouTube" on youtube.com: the site is already on the card
        val name = site.substringBeforeLast('.').substringAfterLast('.')
        val title = entry.title.replace(Regex("\\s+[-–—|·]\\s+${Regex.escape(name)}$", RegexOption.IGNORE_CASE), "")
        val hue = Math.floorMod(site.hashCode(), 360)
        return """<a class="card" href="${escape(entry.url)}"><span class="name">${escape(title)}</span>""" +
            """<span class="site"><span class="dot" style="--h:$hue">${escape(monogram(site))}</span><span>${escape(site)}</span></span></a>"""
    }

    private fun monogram(title: String): String =
        title.trim().firstOrNull()?.uppercase() ?: "•"

    private fun escape(value: String): String = value
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&#39;")

    private val TEMPLATE = """
<!doctype html>
<html lang="es">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1, maximum-scale=1">
<title>PulsoLink</title>
<style>
  :root { color-scheme: dark; }
  * { box-sizing: border-box; -webkit-tap-highlight-color: transparent; }
  html, body { margin: 0; min-height: 100%; }
  body {
    background: #08090B;
    background-image: radial-gradient(120% 70% at 50% -10%, #1A1430 0%, #0B0C10 55%, #08090B 100%);
    color: #ECEDEF;
    font-family: -apple-system, BlinkMacSystemFont, 'Segoe UI', Roboto, sans-serif;
    display: flex; flex-direction: column; align-items: center; justify-content: center;
    min-height: 100vh; padding: 34px 20px 26px;
  }
  .logo { width: 196px; height: auto; display: block; }
  .tag { margin-top: 12px; color: #868D98; font-size: 12.5px; letter-spacing: .03em; }
  form { width: 100%; max-width: 520px; margin-top: 26px; position: relative; }
  input[type=search] {
    width: 100%; height: 52px; border-radius: 26px; border: 1px solid #272C35; background: #12151A;
    color: #ECEDEF; font-size: 15px; padding: 0 54px 0 46px; outline: none; -webkit-appearance: none;
  }
  input[type=search]::placeholder { color: #5F6672; }
  input[type=search]:focus { border-color: #8C7BFF; background: #151821; }
  .go {
    position: absolute; right: 6px; top: 6px; width: 40px; height: 40px; border-radius: 20px; border: 0;
    padding: 0; display: flex; align-items: center; justify-content: center;
    background: #8C7BFF; color: #0A0912;
    transition: background-color .18s ease, color .18s ease, transform .12s ease;
  }
  .go svg { width: 20px; height: 20px; display: block; }
  .go:active { background: #7A68F0; transform: scale(.93); }
  input[type=search]:placeholder-shown ~ .go { background: #1E232B; color: #868D98; }
  input[type=search]:placeholder-shown ~ .go:active { background: #272C35; }
  .glass { position: absolute; left: 16px; top: 16px; width: 20px; height: 20px; opacity: .5; }
  .grid { display: grid; grid-template-columns: repeat(3, 1fr); gap: 10px; width: 100%; max-width: 520px; margin-top: 22px; }
  .tile {
    display: flex; flex-direction: column; align-items: center; gap: 8px; padding: 14px 6px; border-radius: 16px;
    background: #101318; border: 1px solid #1F242C; text-decoration: none; color: #C9CDD4;
    font-size: 11.5px; letter-spacing: .02em;
  }
  .tile:active { background: #171B22; }
  .mono {
    width: 34px; height: 34px; border-radius: 12px; display: flex; align-items: center; justify-content: center;
    font-size: 14px; font-weight: 700; background: #1A1E25; color: #8C7BFF;
  }
  .section { width: 100%; max-width: 520px; margin-top: 24px; }
  .head { display: flex; align-items: center; justify-content: space-between; margin: 0 2px 2px; }
  .head h2 { font-size: 14px; color: #ECEDEF; margin: 0; font-weight: 600; }
  .head a { color: #8C7BFF; font-size: 12.5px; font-weight: 600; text-decoration: none; padding: 10px 0 10px 16px; }
  .cards { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 10px; }
  .card {
    display: flex; flex-direction: column; justify-content: space-between; gap: 12px; min-height: 92px; padding: 13px;
    border-radius: 16px; background: #101318; border: 1px solid #1F242C; text-decoration: none;
  }
  .card:active { background: #171B22; }
  .name {
    display: -webkit-box; -webkit-box-orient: vertical; -webkit-line-clamp: 2; overflow: hidden;
    overflow-wrap: anywhere; color: #ECEDEF; font-size: 13px; font-weight: 500; line-height: 1.4;
  }
  .site { display: flex; align-items: center; gap: 8px; color: #868D98; font-size: 11px; }
  .site > span:last-child { min-width: 0; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
  .dot {
    width: 20px; height: 20px; border-radius: 7px; display: flex; align-items: center; justify-content: center; flex: none;
    font-size: 10.5px; font-weight: 700; background: hsl(var(--h), 38%, 18%); color: hsl(var(--h), 75%, 74%);
  }
  footer { margin-top: auto; padding-top: 28px; color: #5B626D; font-size: 10px; letter-spacing: .12em; text-align: center; line-height: 1.9; }
  footer .sub { color: #3C424B; font-size: 9px; }
</style>
</head>
<body>
  <img class="logo" src="data:image/webp;base64,__LOGO__" alt="PulsoLink">
  <div class="tag">Navegador privado · __ENGINE__</div>
  <form action="__ACTION__" method="get" autocomplete="off">
    <svg class="glass" viewBox="0 0 24 24" fill="#ECEDEF" aria-hidden="true">
      <path d="M15.5 14h-.79l-.28-.27A6.47 6.47 0 0 0 16 9.5 6.5 6.5 0 1 0 9.5 16c1.61 0 3.09-.59 4.23-1.57l.27.28v.79l5 4.99L20.49 19l-4.99-5Zm-6 0A4.5 4.5 0 1 1 14 9.5 4.5 4.5 0 0 1 9.5 14Z"/>
    </svg>
    <input type="search" name="__PARAM__" placeholder="Buscar en la web" autocomplete="off" spellcheck="false" enterkeyhint="go">
    <button class="go" type="submit" aria-label="Buscar">
      <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
        <path d="M5 12h14M13 6l6 6-6 6"/>
      </svg>
    </button>
  </form>
  <div class="grid">__TILES__</div>
  __BOOKMARKS__
  <footer>&copy; 2026 __BRAND__<br><span class="sub">INSPIRADO EN OBSCURA · OBSCURA.SH</span></footer>
</body>
</html>
""".trimIndent()
}
