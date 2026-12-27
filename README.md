<p align="center">
  <img src="docs/icon.png" alt="PulsoLink" width="96" />
</p>

<h1 align="center">PulsoLink para Android</h1>

<p align="center">
  Navegador web oscuro, rápido y minimalista para Android.<br>
  Inspirado en <a href="https://github.com/h4ckf0r0day/obscura">obscura</a> · por <b>Carlos P. Nauto Interactive</b>
</p>

---

## Descargar e instalar

1. Descarga el APK desde [**Releases**](https://github.com/33Javier33/navegadorWeb/releases/latest)
   (o usa `dist/pulsolink-1.9.2.apk` de este repositorio).
2. Abre el archivo en el móvil y permite «instalar apps de origen desconocido» cuando Android lo pida.
3. Abre **PulsoLink** y navega.

Requisitos: Android 7.0 (API 24) o superior, con Android System WebView actualizado.

## Funciones

| | |
|---|---|
| **Interfaz 100 % oscura** | Paleta negra/gris con acento violeta, sin destellos blancos |
| **Modo oscuro forzado** | Oscurece las webs que no tienen tema oscuro propio (algorithmic darkening) |
| **Pestañas** | Varias pestañas simultáneas, en tarjetas con una imagen de cada página; se recuperan al volver a abrir la app |
| **Incógnito** | Pestañas sin historial y con cookies y sesiones separadas, que se borran al cerrarlas |
| **Página de inicio propia** | Nueva pestaña oscura con buscador y accesos rápidos |
| **Menú de enlaces** | Al mantener presionado un enlace o imagen: abrir en otra pestaña, copiar, descargar o compartir |
| **Accesos rápidos** | Editables desde el menú de la página de inicio |
| **Descargas** | Pantalla para abrir, compartir o borrar archivos |
| **Traducción** | Traduce páginas al español en el propio teléfono, a petición o siempre |
| **Bloqueador de anuncios** | En las webs y en YouTube; se puede desactivar en Ajustes |
| **YouTube en segundo plano** | Sigue sonando fuera de la app y con el teléfono bloqueado, con controles |
| **PulsoMusic y PulsoMedia** | Abre en ellas los vídeos y playlists de YouTube desde Compartir, los enlaces y el menú |
| **Actualizaciones** | Avisa cuando hay una versión nueva y la descarga |
| **Inspector** | Elementos, consola con comandos, red, almacenamiento y código de la página |
| **Consola** | Errores de la página, con botón para copiarlos y pegarlos en Claude |
| **Marcadores e historial** | Guardado local, sin cuentas ni sincronización |
| **PulsoMusic** | Con la misma cuenta: ver la biblioteca y agregar canciones y playlists desde YouTube |
| **Contraseñas** | Cifradas (AES-256) con una llave del almacén seguro de Android; solo se abren con la huella o el bloqueo de pantalla, y solo en el sitio donde se guardaron |
| **Seguridad** | Solo HTTPS (sube http→https), bloqueo de rastreadores y anuncios, bloqueo de ventanas emergentes y borrado de datos al salir |
| **Privacidad** | Bloqueo de cookies de terceros y cabecera `DNT` |
| **Buscadores** | DuckDuckGo, Google, Brave, Startpage, Bing |
| **Navegador predeterminado** | Puede abrir los enlaces de otras apps (RoleManager) |
| **Extras** | Buscar en la página, modo escritorio, compartir, copiar enlace, descargas, vídeo a pantalla completa, selector de archivos, cámara/micrófono y geolocalización bajo permiso |

## Compilar

```bash
export ANDROID_HOME=$HOME/Android/Sdk
./gradlew assembleRelease
# APK: app/build/outputs/apk/release/app-release.apk
```

Sin `keystore.properties`, la build de release se firma con la clave de depuración
(instalable, ideal para uso propio). Para firmar con tu propia clave crea
`keystore.properties` en la raíz:

```properties
storeFile=release-keystore.jks
storePassword=********
keyAlias=obscura
keyPassword=********
```

Cada push a `main` compila el APK en GitHub Actions y lo publica como artifact;
los tags `v*` además crean una Release con el APK adjunto.

### Publicar una versión

1. Sube `versionCode` y `versionName` en `app/build.gradle.kts` y compila con la clave de siempre.
2. Copia el APK a `dist/` y actualiza `dist/version.json`.
3. Al llegar a `main`, las apps instaladas ofrecen la actualización.

## Estructura

```
app/src/main/java/com/obscura/browser/
├── MainActivity.kt      # WebView, pestañas, menú, descargas, permisos
├── HomePage.kt          # Página de inicio y de error (HTML oscuro embebido)
├── SettingsActivity.kt  # Motor de búsqueda, privacidad, datos
├── PagesActivity.kt     # Marcadores e historial
├── PageFiles.kt        # Guardar archivos creados por la propia página (blob: y data:)
├── Installer.kt        # Instalar los APK descargados
├── PulsoLibrary.kt     # Cuenta y biblioteca de PulsoMusic
├── PulsoDialogs.kt     # Entrar a PulsoMusic y elegir dónde guardar
├── PulsoMusicActivity.kt # Pantalla «Mi PulsoMusic»
├── PasswordsActivity.kt # Lista de contraseñas guardadas
├── PagePasswords.kt     # Conecta los formularios de las páginas con las contraseñas
├── Vault.kt             # Contraseñas cifradas
├── Unlocker.kt          # Pide la huella o el bloqueo de pantalla
├── Prefs.kt / Store.kt  # Preferencias y almacenamiento local
└── Adapters.kt          # Listas de menú, pestañas y páginas
```

## Privacidad

Todo se guarda en el dispositivo (SharedPreferences y el almacenamiento de WebView).
La app no incluye publicidad. Consulta `dist/version.json` en GitHub para saber si hay una versión nueva. La traducción se hace en el teléfono con Google ML Kit: el texto
de las páginas no se envía a ningún servidor, pero ML Kit descarga los idiomas desde Google y
puede enviarle métricas de uso y diagnóstico.

## Marca

Desarrollado y publicado por **Carlos P. Nauto Interactive**.
La marca aparece en el menú de la app, en la página de inicio, en los ajustes
y en el diálogo «Acerca de».

## Licencia y aviso

© 2026 Carlos P. Nauto Interactive. Código bajo [Apache License 2.0](LICENSE). Ver [NOTICE](NOTICE).

Proyecto independiente y **no oficial**: el nombre de Obscura se usa
solo para reconocer la inspiración. No está afiliado ni respaldado por el proyecto
Obscura. El motor de navegación es Android System WebView, no el motor Rust de Obscura.
