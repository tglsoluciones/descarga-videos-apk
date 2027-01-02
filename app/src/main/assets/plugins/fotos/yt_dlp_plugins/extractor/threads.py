"""Agrega Threads a yt-dlp, que todavía no lo admite.

Lee la publicación de la misma página pública que ve cualquier navegador sin iniciar sesión.
Las fotos van en `x_fotos`, igual que en fotos.py.
"""
import json
import re

from yt_dlp.extractor.common import InfoExtractor
from yt_dlp.utils import ExtractorError, int_or_none, traverse_obj, url_or_none


class ThreadsIE(InfoExtractor):
    _VALID_URL = r'https?://(?:www\.)?threads\.(?:net|com)/(?:@[^/?#]+/post|t|share)/(?P<id>[\w-]+)'

    def _real_extract(self, url):
        pedido = self._match_id(url)
        pagina, respuesta = self._download_webpage_handle(url, pedido, headers={
            # Sin esto Threads entrega la página vacía.
            'Accept': 'text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8',
            'Sec-Fetch-Mode': 'navigate',
        })
        # Los enlaces de "compartir" (/share/…) llevan a la dirección verdadera.
        final = respuesta.url
        codigo = self._search_regex(
            r'/(?:post|t)/([\w-]+)', final, 'código', default=None)
        if not codigo:
            if '/login' in final:
                self.raise_login_required()
            raise ExtractorError('This post is unavailable', expected=True)

        post = next((m for m in self._publicaciones(pagina) if m.get('code') == codigo), None)
        if not post:
            self.raise_login_required('Threads did not show the post; it may be private. Log in')

        videos, fotos = self._contenido(post)
        autor = traverse_obj(post, ('user', 'username', {str}))
        texto = traverse_obj(post, ('caption', 'text', {str})) or ''
        titulo = next((r.strip() for r in texto.splitlines() if r.strip()), None) or f'Threads de {autor or codigo}'
        comun = {
            'title': titulo[:80],
            'description': texto or None,
            'uploader': autor,
            'timestamp': int_or_none(post.get('taken_at')),
        }
        if len(videos) > 1:
            entradas = [{**comun, 'id': f'{codigo}_{i}', **v} for i, v in enumerate(videos, 1)]
            return {**self.playlist_result(entradas, codigo), **comun, 'x_fotos': fotos}
        return {**comun, 'id': codigo, 'formats': [], **(videos[0] if videos else {}), 'x_fotos': fotos}

    def _publicaciones(self, pagina):
        """Las publicaciones principales de la página. Las respuestas y sugerencias no están en data.media."""
        for bloque in re.findall(r'<script type="application/json"[^>]*>(.*?)</script>', pagina, re.DOTALL):
            if '"media"' not in bloque:
                continue
            try:
                pendientes = [json.loads(bloque)]
            except ValueError:
                continue
            while pendientes:
                nodo = pendientes.pop()
                if isinstance(nodo, dict):
                    media = traverse_obj(nodo, ('data', 'media', {dict}))
                    if media and media.get('code'):
                        yield media
                    pendientes.extend(nodo.values())
                elif isinstance(nodo, list):
                    pendientes.extend(nodo)

    def _contenido(self, post):
        """Videos y fotos propios o, si no tiene, los de la publicación que cita o repite."""
        candidatos = [post, *traverse_obj(post, ('text_post_app_info', (
            'linked_inline_media', ('share_info', ('quoted_post', 'quoted_attachment_post', 'reposted_post'))), {dict}))]
        for candidato in candidatos:
            videos, fotos = [], []
            for parte in traverse_obj(candidato, ('carousel_media', ..., {dict})) or [candidato]:
                imagenes = traverse_obj(parte, ('image_versions2', 'candidates', lambda _, v: url_or_none(v['url'])))
                mejor = max(imagenes, key=lambda i: int_or_none(i.get('width')) or 0, default={}).get('url')
                formatos, vistos = [], set()
                for v in traverse_obj(parte, ('video_versions', lambda _, v: url_or_none(v['url']))):
                    # La misma versión suele venir repetida.
                    if v['url'] in vistos:
                        continue
                    vistos.add(v['url'])
                    formatos.append({
                        'format_id': str(v.get('type') or len(formatos)),
                        'url': v['url'],
                        'ext': 'mp4',
                        'width': int_or_none(v.get('width')),
                        'height': int_or_none(v.get('height')),
                    })
                if formatos:
                    videos.append({'formats': formatos, 'thumbnail': mejor})
                elif mejor:
                    fotos.append(mejor)
            if videos or fotos:
                return videos, fotos
        return [], []
