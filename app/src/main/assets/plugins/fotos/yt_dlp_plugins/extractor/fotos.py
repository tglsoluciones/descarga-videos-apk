"""Agrega a yt-dlp las fotos de las publicaciones de X y TikTok, que por defecto ignora.

Deja las direcciones en `x_fotos`. Si yt-dlp cambia por dentro y esto falla,
la publicación se procesa igual, solo que sin fotos.
"""
from yt_dlp.extractor.common import InfoExtractor
from yt_dlp.extractor.tiktok import TikTokIE
from yt_dlp.extractor.twitter import TwitterIE
from yt_dlp.utils import traverse_obj, url_or_none


class FotosTwitterIE(TwitterIE, plugin_name='fotos'):
    def _extract_status(self, twid):
        status = super()._extract_status(twid)
        self._fotos = [
            f'{url}?name=orig' for url in traverse_obj(status, (
                'extended_entities', 'media', lambda _, m: m['type'] == 'photo',
                'media_url_https', {url_or_none}))]
        return status

    def _real_extract(self, url):
        self._fotos = []
        info = super()._real_extract(url)
        # Un tuit sin video pero con un enlace externo llega como redirección: mandan las fotos.
        if self._fotos and info.get('_type') in ('url', 'url_transparent'):
            info = {'id': info.get('display_id') or info.get('id'), 'title': info.get('title'), 'formats': []}
        return {**info, 'x_fotos': self._fotos}


class TikTokPhotoIE(InfoExtractor):
    # Las publicaciones de fotos usan /photo/ en vez de /video/, con el mismo número.
    _VALID_URL = r'https?://(?:www\.)?tiktok\.com/@(?P<user>[\w.-]*)/photo/(?P<id>\d+)'

    def _real_extract(self, url):
        user, post_id = self._match_valid_url(url).group('user', 'id')
        return self.url_result(f'https://www.tiktok.com/@{user or "_"}/video/{post_id}', TikTokIE)


class FotosTikTokIE(TikTokIE, plugin_name='fotos'):
    def _parse_aweme_video_web(self, aweme_detail, *args, **kwargs):
        info = super()._parse_aweme_video_web(aweme_detail, *args, **kwargs)
        info['x_fotos'] = traverse_obj(aweme_detail, (
            'imagePost', 'images', ..., 'imageURL', 'urlList', 0, {url_or_none}))
        return info

    def _parse_aweme_video_app(self, aweme_detail):
        info = super()._parse_aweme_video_app(aweme_detail)
        info['x_fotos'] = traverse_obj(aweme_detail, (
            'image_post_info', 'images', ..., 'display_image', 'url_list', -1, {url_or_none}))
        return info
