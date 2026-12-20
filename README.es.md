<div align="center">

# YtClip

**Descarga, recorta y conserva vídeos y audio — rápido, limpio y totalmente tuyo.**
Un descargador de Android premium basado en yt-dlp · FFmpeg · aria2c

[English](README.md) · [العربية](README.ar.md) · [中文](README.zh.md) · [हिन्दी](README.hi.md) · **Español** · [Français](README.fr.md) · [বাংলা](README.bn.md) · [Português](README.pt.md) · [Русский](README.ru.md) · [اردو](README.ur.md)

</div>

> **Aviso legal.** YtClip es una herramienta de uso general. Descarga solo contenido que te pertenezca o que tengas
> permiso para descargar, y respeta las condiciones de servicio de los sitios que uses y la legislación de tu país.
> Consulta [Aviso legal](#legal-es).

---

### Por qué YtClip
YtClip combina la potencia de **yt-dlp** con una interfaz diseñada como una aplicación moderna de iOS/Material:
una lista completa de formatos con tamaños precisos, un recortador exacto, un medidor de velocidad en vivo, gestión
de la cola y un navegador integrado — todo en un solo APK, sin anuncios y sin necesidad de cuentas.

### Funciones destacadas
| | |
|---|---|
| **Navegar y descargar** | Navegador integrado (YouTube, Facebook, Instagram, TikTok, X) con un botón **Descargar** de un toque, bloqueo de anuncios y rastreadores, y detección de enlaces desde el portapapeles, Compartir y «Abrir con». Añade tus propios sitios, navega en **modo incógnito** (sin cookies, sin historial, sin búsquedas guardadas) y **captura todos los enlaces de vídeo** de una página. |
| **Lista de calidades inteligente** | Todas las calidades reales desde 144p hasta **4K**, además de **M4A / MP3 128K / MP3 320K**, cada una con una estimación de tamaño honesta (el tamaño del archivo que se descargará realmente). La lista completa aparece en pocos segundos. |
| **Recorte preciso** | Dos modos: un **control deslizante** de intervalo con ajustes de ±1 s / ±10 s y valores predefinidos, o **escribir** horas:minutos:segundos. Los tamaños se actualizan en vivo para el clip, y el panel muestra *"Clip 0:45 of 3:10:40 · about 34 MB"*. |
| **Ajustes predefinidos y memoria por sitio** | Guarda tu calidad, subtítulos y extras favoritos como un **ajuste predefinido** y aplícalo con un toque. YtClip también recuerda las últimas opciones que usaste en cada sitio y las preselecciona. |
| **Carátula y miniaturas** | La miniatura siempre se incrusta como carátula (sin archivos de imagen sueltos). También se incrustan el título, los capítulos y los metadatos. Se muestran miniaturas para las descargas de la cola y para los archivos guardados. |
| **Subtítulos y traducción** | Opcional: original, inglés, árabe, francés, español o cualquier código de idioma, incluidos los subtítulos traducidos automáticamente por YouTube. Incrustalos en el vídeo o guárdalos como `.srt`. O descarga solo los subtítulos. |
| **Descargas turbo** | aria2c con hasta 16 conexiones por archivo, cola en paralelo (1–3 a la vez), límite de velocidad, retorno automático seguro y **reintento automático** cuando se corta la conexión. |
| **Medidor de velocidad en vivo** | Velocidad total, pico y media con un gráfico en vivo en la pestaña Descargas, velocidad y tiempo restante por archivo, y velocidad en la notificación. |
| **Una cola que sobrevive** | Pausa / reanuda / cancela cada descarga, *Pausar todo*, *Cancelar todo*, descarga en segundo plano con notificación persistente, reanudación desde archivos parciales. La cola se guarda en el dispositivo y vuelve si Android cierra la aplicación. Mantén pulsada una descarga para **ejecutarla a continuación**; **reintenta** o **borra** las descargas fallidas; consulta cuánto queda y cuánto tardará. |
| **Empezar ahora** | Una descarga que espera la ventana de programación, el Wi-Fi o una red sin límite de datos puede iniciarse de inmediato con un toque. |
| **Listas de reproducción y lotes** | Elige vídeos de una lista de reproducción, pega varios enlaces a la vez, comparte varios enlaces con YtClip o importa enlaces desde un archivo de texto. Modo opcional de un toque (sin panel). |
| **SponsorBlock** | Recorta opcionalmente los segmentos de patrocinio, introducciones y cierres. |
| **Biblioteca** | Busca, filtra (vídeo / audio / subtítulos), ordena, renombra, comparte, elimina; miniaturas, etiquetas `720P \| duración` e insignias **CC**; totales de almacenamiento. Toca un archivo para reproducirlo, mantén pulsado para seleccionar varios y abre **detalles** para ver el tipo, el tamaño, la duración, la resolución, la tasa de bits y la fecha. |
| **Reproductor integrado** | Reproduce un archivo descargado dentro de la aplicación: reproducir / pausar, barra de progreso, velocidad (0,5× a 2×), pantalla completa y compartir. |
| **Ponle nombre y no descargues dos veces** | Escribe el nombre del archivo en el panel de descarga; el panel te avisa cuando el vídeo ya se había descargado. |
| **Estadísticas y exportación** | Estadísticas de descarga (hoy, últimos 7 días, vídeo / audio, tamaño de la biblioteca) e historial de descargas como archivo CSV. |
| **Búsqueda en ajustes e idioma** | Busca en los ajustes y elige el idioma de la aplicación: el del sistema o uno de los diez idiomas más hablados (inglés, chino, hindi, español, árabe, francés, bengalí, portugués, ruso y urdu). |
| **Temas** | 4 fondos + **Automático** (sigue al sistema) × 10 colores de acento vivos, animaciones sutiles (se pueden desactivar). |
| **Diez idiomas y RTL** | Toda la interfaz está traducida a los diez idiomas más hablados y se muestra de derecha a izquierda cuando tu teléfono usa árabe o urdu. |
| **Cuenta de Google** | Inicia sesión dentro de la aplicación (o importa `cookies.txt`) para vídeos con restricción de edad y comprobaciones de robot. Las cookies se guardan solo en tu dispositivo. |
| **Toques profesionales** | Aviso de poco almacenamiento, accesos directos del lanzador (*Pegar y descargar*, *Pegar y descargar audio*, *Descargas*), informe de cierre inesperado en el siguiente inicio, registro completo de errores de las descargas fallidas, registro de cambios dentro de la aplicación. |

### Instalación

**Desde una versión publicada (lo más fácil)**

1. Abre la página **Releases** del repositorio y descarga el último `app-release.apk` junto con `sha256sums.txt`.
2. Comprueba la descarga (recomendado): `sha256sum -c sha256sums.txt`.
3. Instala el APK: permite «orígenes desconocidos» y elige *Instalar de todos modos* si Play Protect avisa sobre el desarrollador.

YtClip necesita **Android 10 (API 29) o posterior** en un dispositivo **arm64-v8a**.

**Compilar en la nube (sin Android Studio)**

1. Haz un fork de este repositorio en GitHub (o súbelo a tu propio repositorio).
2. Abre **Actions → CI → Run workflow**. El flujo de trabajo ejecuta las pruebas unitarias y Android lint, compila el APK de versión reducido, lo verifica y escribe su suma de comprobación SHA-256.
3. Con *publish* activado, se crea una **Release** de GitHub con la etiqueta `v<versión>` con el APK firmado, la suma de comprobación y el informe de verificación. Con *publish* desactivado, descarga el APK desde los **Artifacts** de la ejecución (`ytclip-release-apk`).
4. El flujo de trabajo **CI** se ejecuta en cada push y pull request y conserva un APK de depuración (`ytclip-debug-apk`) durante 7 días.

**Compilar en tu ordenador**

```bash
git clone <repository-url>
cd YtClip
tools/ci.sh                     # every check CI runs, a debug APK and the shrunk release APK
tools/ci.sh --release           # the same, and a signed release APK in build/dist/
```

Requisitos: JDK 17 y el SDK de Android (compile SDK 36 con build-tools). Gradle 9.9.3 viene del wrapper (Android Gradle Plugin 9.5.3, Kotlin 2.5.0), y su descarga se comprueba con la suma de comprobación SHA-256 oficial. `tools/ci.sh` también necesita Rust (con el objetivo `aarch64-linux-android`), cargo-ndk y un NDK: compila el motor de Rust para las pruebas y para el APK.

*Firma.* Android se niega a instalar un paquete sin firmar, por lo que el APK de versión siempre va firmado. Sin una clave propia, se firma con la clave de desarrollo pública de `keystore/ytclip-dev.p12`: cualquiera que pueda leer el repositorio puede compilar un APK que Android aceptaría como actualización de YtClip. Para una versión real, crea tu propia clave (`keytool -genkeypair -v -keystore ytclip-release.jks -keyalg RSA -keysize 4096 -validity 10000 -alias ytclip`), guárdala en privado y define estas variables de entorno antes de `tools/ci.sh --release` o añade los secretos correspondientes del repositorio al flujo de trabajo **CI**:

| Variable de entorno | Secreto de GitHub | Significado |
|---|---|---|
| `YTCLIP_KEYSTORE_FILE` | `YTCLIP_KEYSTORE_BASE64` (base64 del keystore) | archivo keystore |
| `YTCLIP_KEYSTORE_PASSWORD` | `YTCLIP_KEYSTORE_PASSWORD` | contraseña del keystore |
| `YTCLIP_KEY_ALIAS` | `YTCLIP_KEY_ALIAS` | alias de la clave |
| `YTCLIP_KEY_PASSWORD` | `YTCLIP_KEY_PASSWORD` | contraseña de la clave |

Un APK firmado con tu propia clave no puede actualizar uno firmado con la clave de desarrollo: desinstala YtClip una vez antes de cambiar.

*Emulador / x86_64.* El APK solo contiene bibliotecas nativas `arm64-v8a`. Para un emulador x86_64, compila ambas ABIs:

```bash
YTCLIP_ABIS=arm64-v8a,x86_64 tools/ci.sh
```

### Flujos de trabajo

| Flujo de trabajo | Cuándo | Qué hace |
|---|---|---|
| **CI** (`.github/workflows/ci.yml`), job `verify` | push y pull request en `main`, o manual | pruebas unitarias, Android lint, APK de depuración, APK de lanzamiento reducido, verificación del APK; permisos de solo lectura |
| **CI** (`.github/workflows/ci.yml`), job `release` | manual | pruebas, lint, APK de versión firmado o sin firmar, verificación, suma de comprobación, versión de GitHub opcional `v<versionName>` |

Todas las acciones de terceros están fijadas a un commit y Dependabot las actualiza semanalmente, junto con las dependencias de Gradle. Ambos trabajos ejecutan `tools/ci.sh`, que también compila el motor de Rust y compara sus respuestas con la referencia de Kotlin.

### Uso de la aplicación
1. **Explorar** → abre un vídeo (o pega un enlace en Inicio) → toca **Descargar**.
2. Elige una calidad de la lista, opcionalmente **recorta**, añade **subtítulos** y luego **Descargar**.
   Toca una etiqueta bajo **Ajustes predefinidos** para aplicar un conjunto de opciones guardado, o **Guardar ajuste predefinido** para conservar las actuales.
3. Sigue el progreso en **Descargas** (medidor de velocidad, controles por archivo). Los archivos terminados aparecen en **Descargados** y en tu galería (`Movies/YtClip`, `Music/YtClip`).

### Ajustes
Calidad predeterminada · metadatos, capítulos y carátula · patrón del nombre de archivo · dividir por capítulos · nombres de archivo seguros · formatos de subtítulos y miniatura · subtítulos automáticos · carátula cuadrada · categorías de SponsorBlock · carpeta de descargas · descargas turbo · descargas simultáneas · conexiones por descarga · límite de velocidad · preguntar antes de descargar · solo Wi-Fi · reintento automático · recorte preciso · recordar opciones por sitio · cuenta de Google · opciones adicionales de yt-dlp · proxy · **versión del motor y actualización** · fragmentos en paralelo · ofrecer descargar los enlaces copiados · actualizaciones automáticas del motor · notificar cuando termine una descarga · forzar IPv4 · omitir la comprobación de certificados (con confirmación) · pausar en redes con límite de datos · agente de usuario · cabeceras HTTP personalizadas · ventana de programación de descargas · cliente de reproducción de YouTube · ID de sincronización de datos · argumentos adicionales del extractor de YouTube · canal de actualización de yt-dlp · sin archivos parciales · leer las listas de reproducción completas · registro de descargas · borrar archivos temporales · historial · copia de seguridad de los ajustes · novedades.
El tema, el color de acento y las animaciones se eligen con el botón de la paleta en Explorar o en Ajustes; los ajustes se pueden buscar, y el idioma de la aplicación (el del sistema o uno de diez idiomas) se elige en Ajustes.

### Solución de problemas
- **Las descargas se detuvieron y la notificación dice que Android las pausó.** Android 15 limita el trabajo en segundo plano a seis horas. YtClip aparca la cola, te avisa y continúa cuando vuelves a abrir la aplicación.
- **Una descarga dice «En espera…».** Está esperando la ventana de programación, el Wi-Fi o una red sin límite de datos. Tócala y elige **Descargar ahora** para empezar igualmente.
- **La aplicación se cerró y la cola parece vacía.** Abre la pestaña **Descargas**: la cola guardada se restaura cuando el motor ha arrancado.
- **La primera descarga tarda más.** El motor arranca y se prepara en segundo plano; la lista de calidades se lee del reproductor de YouTube en aproximadamente un segundo. Ajustes → *Motor de descarga* muestra la versión de yt-dlp y la actualiza.
- **Falta una calidad.** La lista proviene del reproductor de YouTube en aproximadamente un segundo; cuando esa respuesta solo indica unos pocos formatos, la lista completa de la lectura de yt-dlp la sustituye en cuanto está lista.
- **Una descarga falló.** YtClip reintenta en tres pasos (rica → directa segura → modo de compatibilidad de archivo único), se reinicia limpiamente y trata la falta o limitación de subtítulos como algo no grave. Si falla el corte del clip con FFmpeg, se prueba un cortador del sistema por copia de flujo para archivos compatibles; puede empezar en el siguiente fotograma clave y ser menos preciso. Si sigue fallando, toca el elemento en **Descargas** para ver el registro completo (cópialo o compártelo).
- **Google rechaza el inicio de sesión dentro de la aplicación.** Usa *Importar cookies.txt* desde tu navegador.
- **El modo turbo no funciona en un sitio.** YtClip reintenta automáticamente sin él; también puedes desactivarlo en Ajustes.
- **Mantén el motor actualizado** (Ajustes → Motor de descarga). Las versiones recientes de yt-dlp también corrigen un problema de seguridad relacionado con aria2c.

### Cómo funciona
La interfaz (`MainActivity` y sus archivos de funciones) se comunica con `DL`, un motor para todo el proceso que gestiona la cola, la caché de metadatos, los reintentos, las cookies y el guardado en MediaStore. `DL` ejecuta **youtubedl-android** (yt-dlp + Python + QuickJS) con **FFmpeg** y **aria2c**, y mantiene vivo un servicio en primer plano mientras hay descargas. Como el motor vive durante todo el proceso, girar el teléfono o cambiar el tema nunca interrumpe una descarga. La lista de calidades se lee directamente de la API del reproductor de YouTube, con los mismos clientes de reproductor que yt-dlp usa por defecto, y una única lectura de yt-dlp, compartida por el panel y la descarga, proporciona los flujos exactos. La pestaña de ajustes, la pestaña de descargas y el reproductor integrado los describe el núcleo de Rust como un árbol de elementos y los dibuja `Renderer.kt`; cada toque vuelve al núcleo.

```
app/src/main/java/com/khaledmmg/ytclip/
  MainActivity.kt      ciclo de vida, navegación, portapapeles, informe de cierre inesperado
  BrowseTab.kt         navegador, sugerencias de búsqueda, diálogos de tema y cuenta
  DownloadSheet.kt     lista de calidades, herramientas de recorte, subtítulos, ajustes predefinidos, listas de reproducción
  DownloadsPane.kt     lo que la pestaña de descargas lee del dispositivo: los archivos de la biblioteca, sus imágenes y detalles
  Renderer.kt          dibuja las pantallas y el reproductor que describe el núcleo de Rust
  PlayerView.kt        la imagen del reproductor integrado (MediaPlayer + SurfaceView)
  Core.kt, Res.kt      el puente con el núcleo de Rust; los recursos que nombra (los escribe tools/gen_res.py)
  Done.kt, Sites.kt    memoria de vídeos descargados, sitios personalizados
  Ui.kt                pequeños ayudantes de interfaz
  Downloader.kt        objeto DL: control de la cola, servicio en primer plano, cookies, arranque y actualización del motor
  QueueStore.kt        guardado y restauración de la cola, limpieza de restos
  EngineOptions.kt     opciones de yt-dlp compartidas por todas las peticiones
  InfoJobs.kt          lecturas de metadatos y listas de reproducción
  TaskRunner.kt        una descarga: reintentos, progreso, velocidad, recorte
  MediaStoreSave.kt    escritura del archivo terminado en Movies/ o Music/
  Notifier.kt          notificaciones de progreso y de «guardado»
  KeepAliveService.kt  servicio en primer plano
  ResumeJob.kt         vuelve a arrancar el motor cuando el proceso fue eliminado o el teléfono se reinició
  Background.kt        exención de la optimización de batería
  Presets.kt, Util.kt, ExtraArgs.kt, Qualities.kt, FastMeta.kt, SpeedGraphView.kt
app/src/test/          pruebas unitarias de los ayudantes puros (se ejecutan con ./gradlew testDebugUnitTest)
app/src/engine/        el motor: Rust a través de JNI, con la referencia de Kotlin como alternativa
tools/verify_apk.py    comprobaciones del APK que ejecuta tools/ci.sh
tools/ci.sh           el único comando que ejecuta CI: comprobaciones, motor de Rust, APK de depuración o de versión
tools/gen_strings.py   escribe values/strings.xml y values-<idioma>/strings.xml (diez idiomas) desde tools/strings/*.tsv
tools/gen_res.py       escribe Res.kt y res/values/ids.xml a partir de los ids y textos que usa el núcleo de Rust
tools/install_test.sh  instala el APK en un emulador o dispositivo y comprueba que sus pantallas se abren
rust/ytclip-engine/    el puerto en Rust de la referencia y su puente JNI; core/screen/ describe las pantallas
```

### Privacidad
Sin analíticas, sin anuncios, sin servidor. Las llamadas de red van solo a:

- los sitios que navegas y de los que descargas;
- los endpoints públicos de sugerencias y oEmbed de YouTube (sugerencias de búsqueda, vistas previas instantáneas), la página de visualización móvil (duración del vídeo) y el endpoint del reproductor de YouTube (la lista rápida de formatos);
- SponsorBlock, solo cuando SponsorBlock está activado;
- GitHub, para comprobar y descargar actualizaciones del motor de descarga.

Las cookies se guardan solo en tu dispositivo y se envían solo a los sitios a los que pertenecen. Las copias de seguridad del sistema están desactivadas para la aplicación, por lo que tus cookies de Google nunca se copian a la nube ni a otro dispositivo, y un archivo de copia de seguridad de los ajustes nunca las contiene. El informe de cierre inesperado se escribe en el almacenamiento privado de la aplicación y solo sale del dispositivo si lo compartes.

<a name="legal-es"></a>
### Aviso legal
Descarga solo contenido que te pertenezca o que tengas permiso para descargar. Respeta las condiciones de servicio de los sitios que uses y la legislación de tu país.

YtClip no está afiliado, respaldado ni patrocinado por YouTube ni por ningún otro sitio del que pueda descargar. Descargar de un sitio puede infringir sus condiciones de servicio, salvo que el contenido se ofrezca allí para descarga, sea de dominio público o tengas el permiso del titular de los derechos. Los desarrolladores no alojan, indexan ni distribuyen ningún contenido, y no facilitan acceso a ningún contenido. Tú eres el único responsable de cómo usas la aplicación.

### Créditos y licencia
[yt-dlp](https://github.com/yt-dlp/yt-dlp) · [youtubedl-android](https://github.com/yausername/youtubedl-android) · [FFmpeg](https://ffmpeg.org) · [aria2](https://aria2.github.io) · [QuickJS](https://bellard.org/quickjs/) · [Material Components](https://github.com/material-components/material-components-android) · [AndroidX RecyclerView](https://developer.android.com/jetpack/androidx/releases/recyclerview)

YtClip es software libre bajo la [Licencia Pública General de GNU v3.0](LICENSE). Las licencias de los componentes incluidos se enumeran en [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).

### Registro de cambios (recientes)
- **13.5** — mantenimiento: las herramientas de compilación están al día (Gradle 9.9.4, la acción de configuración de Gradle 6.5.0) y la biblioteca JSON de las pruebas (org.json 20261213); la aplicación en sí no cambia.
- **13.4** — la pestaña de descargas (la cola, la biblioteca y el medidor de velocidad) la describe el núcleo de Rust igual que la pestaña de ajustes y el reproductor integrado, y la dibuja `Renderer.kt`; cada toque vuelve al núcleo.
- **13.3** — el reproductor integrado lo describe el núcleo de Rust igual que la pestaña de ajustes y lo dibuja el mismo renderizador sobre las demás pantallas (reproducir y pausar, la posición, la velocidad, los controles, pantalla completa, compartir); al salir de la aplicación el archivo se pausa y al volver continúa, y Atrás cierra primero el reproductor. La ventana de descarga muestra las calidades enseguida: la lista viene de la API del reproductor de YouTube, con los tamaños reales en cuanto se leen, y solo se pregunta a yt-dlp cuando esa no ha respondido.
- **13.2** — la pestaña de ajustes y la barra con las tres pestañas las describe el núcleo de Rust como un árbol de elementos y las dibuja `Renderer.kt`; cada toque vuelve al núcleo; la prueba de instalación recorre las pantallas en un emulador.
- **13.1** — toda regla que no es una pantalla vive en el núcleo de Rust: la cola y su archivo, los preajustes, el historial, el registro, la lista de archivos terminados, los sitios personalizados, la copia de seguridad de los ajustes y las estadísticas; Ajustes → Acerca de muestra lo que la autocomprobación del núcleo encontró al iniciar.
- **13** — la lógica empieza a pasar a Rust: el nuevo núcleo responde a un comando JSON cada vez, leído y escrito con el lector y el escritor JSON propios de Android.
- **12.1** — se corrige el fallo al iniciar la aplicación en la versión de lanzamiento (el reductor había eliminado código que el descargador necesita para descomprimir sus archivos); ahora los ajustes muestran el resultado de la autocomprobación del motor Rust.
- **12.0** — versión de mantenimiento: el motor Rust integrado se reconstruyó con la biblioteca jni 0.22 más reciente; no cambia nada en pantalla.
- **11.1** — todas las calidades aparecen en pocos segundos (la lista rápida usa ahora los mismos clientes de reproductor de YouTube que yt-dlp usa por defecto, y desaparece la segunda lectura, más lenta); miniaturas en la cola y en la biblioteca; nuevo icono de la aplicación; la interfaz está traducida a los diez idiomas más hablados (inglés, chino, hindi, español, árabe, francés, bengalí, portugués, ruso y urdu).
- **11.0** — reproductor integrado (velocidad, pantalla completa, compartir); filtros de biblioteca, selección múltiple y detalles de archivo; herramientas de cola (ejecutar a continuación, reintentar / borrar fallidas, tamaño restante y tiempo estimado); nombre de archivo personalizado, aviso de duplicado y audio con un toque; sitios personalizados, navegación en incógnito y capturador de enlaces de la página; compartir o importar varios enlaces; búsqueda en ajustes, idioma de la aplicación, estadísticas y exportación del historial a CSV; nuevo acceso directo «Pegar y descargar audio»; herramientas actualizadas (Gradle 9.9.3, Android Gradle Plugin 9.5.3, Kotlin 2.4.21, appcompat 1.8.0) y firma de la versión corregida.
- **10.0** — la cola de descargas se guarda en el dispositivo y se restaura después de que Android cierre la aplicación; se gestiona el límite de seis horas en segundo plano de Android 15 (las descargas se pausan y continúan cuando vuelves a abrir YtClip); toca una descarga en espera para iniciarla ahora; los archivos permanecen ocultos en la galería hasta que están completos y se limpian los archivos temporales sobrantes; tus cookies de Google nunca se incluyen en las copias de seguridad del sistema; nuevos ajustes (ventana de programación, proxy, cabeceras personalizadas, dividir por capítulos, registro e historial de descargas, copia de seguridad de los ajustes); ajustes predefinidos y memoria por sitio; interfaz en árabe con diseño de derecha a izquierda; «omitir la comprobación de certificados» pide confirmación y desactiva el solucionador de YouTube descargado mientras está activo; las listas solo redibujan lo que cambia; las versiones de lanzamiento se reducen con R8 y se pueden firmar; el código se divide en archivos más pequeños, con pruebas unitarias y CI.
- **9.1** — corrige los campos de tiempo de recorte retrasados y añade una insignia de duración del clip; añade un retorno limpio de descarga en tres etapas y subtítulos no graves; mide la velocidad a partir del crecimiento real del archivo (incluidos el modo turbo y los clips), estima el tiempo restante cuando hay información de tamaño y añade un recorte por copia de flujo del sistema para medios compatibles.
- **9.0** — paletas vivas + tema Automático, nuevo icono de la aplicación, ajustes agrupados, barra de Descarga fija, medidor de velocidad en vivo, sugerencias de búsqueda y búsquedas recientes, cambio de nombre, aviso de poco almacenamiento, reintento automático, accesos directos del lanzador, lecturas más rápidas (detalles más ligeros, precarga de enlaces, valores predeterminados más rápidos).
- **8.0** — caché persistente de yt-dlp (corrige lecturas de varios minutos), tamaños precisos que tienen en cuenta el recorte, carátula incrustada, iconos refinados.
- **7.x** — turbo con aria2c, listas de reproducción, enlaces por lotes, SponsorBlock, informe de cierre inesperado, lista de calidades al estilo SnapTube.
