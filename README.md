# Descarga Videos

App para Android que guarda en el teléfono videos, fotos y audio de Instagram, TikTok, Facebook, X, YouTube, Threads y los demás sitios que admite yt-dlp a partir de su enlace. También convierte videos a MP4, MP3, M4A o GIF, les cambia el tamaño y mejora la imagen, sin internet.

## Instalar

Descarga la [última versión](https://github.com/tglsoluciones/descarga-videos-apk/raw/apk/DescargaVideos.apk) y ábrela en el teléfono. Necesita Android 7 o posterior.

Usa la app solo con contenido propio o que tengas permiso de guardar.

## Compilar

Hace falta JDK 17 o posterior, el SDK de Android (plataforma 36) y Gradle 8.13 o posterior:

```
gradle assembleRelease
```

Sin un archivo `firma.properties`, la APK sale sin firmar. Para firmarla con tu propia llave, créalo en la raíz del proyecto con `archivo` (ruta de la llave, relativa a `app/`), `clave` y `alias`. Una APK firmada con otra llave no se instala encima de la publicada aquí.

## Licencia

[GPL-3.0](LICENSE). La app incluye o usa estos programas:

- [youtubedl-android](https://github.com/yausername/youtubedl-android) (GPL-3.0), versión 0.18.1
- [yt-dlp](https://github.com/yt-dlp/yt-dlp), versión 2026.12.12
- [FFmpeg](https://ffmpeg.org) y [Python](https://www.python.org), en los paquetes de youtubedl-android
- [AndroidX Media3](https://github.com/androidx/media) (Apache-2.0), versión 1.9.0
- Letra [Archivo](https://github.com/Omnibus-Type/Archivo) (SIL Open Font License 1.1)
