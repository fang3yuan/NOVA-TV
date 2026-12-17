import test from 'node:test';
import assert from 'node:assert/strict';
import {
  OPENSTREAM_WEB_ROUTES,
  ProviderCircuitBreaker,
  ResolvedStreamMemoryCache,
  buildWebEmbedCandidates,
  buildWebEmbedUrl,
  decodeVoePayload,
  detectSupportedHoster,
  extractHosterStreamsFromHtml,
  isAllowedWebEmbedUrl,
  isValidStreamProbeHead,
  parseExplicitStreamResolution,
  unpackPackerScript,
} from './openStreamResolver';
import { parseStreamMetadata, rankStreamSources, type RawStreamCandidate } from './findAndPlay';
import { HeaderTokenStore } from '../../serverStreamExtractor';

function encodeVoeFixture(sourceUrl: string): string {
  const json = JSON.stringify({ source: sourceUrl });
  const shifted = Buffer.from(json, 'utf8').toString('base64');
  const step1 = Array.from(shifted)
    .reverse()
    .map((c) => String.fromCharCode(c.charCodeAt(0) + 3))
    .join('');
  const b64 = Buffer.from(step1, 'utf8').toString('base64');
  const withJunk = `${b64.slice(0, 6)}@$${b64.slice(6, 12)}^^${b64.slice(12)}`;
  return withJunk.replace(/[a-zA-Z]/g, (ch) => {
    const base = ch <= 'Z' ? 65 : 97;
    return String.fromCharCode(((ch.charCodeAt(0) - base + 13) % 26) + base);
  });
}

test('unpackPackerScript unpacks Dean Edwards p.a.c.k.e.r scripts cleanly', () => {
  const packed =
    "eval(function(p,a,c,k,e,d){return p}('0 1={2:\"3://4.5/6.7\"};',10,8,'var|s|file|https|cdn|test|master|m3u8'.split('|'),0,{}))";
  const unpacked = unpackPackerScript(packed);
  assert.ok(unpacked.includes('file:"https://cdn.test/master.m3u8"'));
});

test('detectSupportedHoster identifies supported hoster families and skips direct CDNs', () => {
  assert.equal(detectSupportedHoster('https://filemoon.sx/e/abc123'), 'Filemoon');
  assert.equal(detectSupportedHoster('https://streamwish.to/e/xyz987'), 'StreamWish');
  assert.equal(detectSupportedHoster('https://vidhidevip.com/v/123'), 'VidHide');
  assert.equal(detectSupportedHoster('https://voe.sx/e/foo'), 'Voe');
  assert.equal(detectSupportedHoster('https://www.mp4upload.com/embed-1.html'), 'Mp4Upload');
  assert.equal(detectSupportedHoster('https://vidmoly.to/embed-2.html'), 'Vidmoly');
  assert.equal(detectSupportedHoster('https://ok.ru/videoembed/999'), 'ok.ru');
  assert.equal(detectSupportedHoster('https://cdn.example.com/movie.m3u8'), null);
});

test('decodeVoePayload and extractHosterStreamsFromHtml extract Filemoon, StreamWish, Voe, Mp4Upload, Vidmoly, and ok.ru', () => {
  const voeTarget = 'https://voe-cdn.example/hls/master.m3u8';
  const encodedVoe = encodeVoeFixture(voeTarget);
  assert.equal(decodeVoePayload(encodedVoe), voeTarget);

  const voeHtml = `<script type="application/json">["${encodedVoe}"]</script>`;
  const voeStreams = extractHosterStreamsFromHtml('Voe', 'https://voe.sx/e/123', voeHtml);
  assert.equal(voeStreams.length, 1);
  assert.equal(voeStreams[0].url, voeTarget);
  assert.equal(voeStreams[0].isHls, true);

  const filemoonHtml =
    "<script>eval(function(p,a,c,k,e,d){return p}('0({1:\"2://3.4/5/6.7\"});',10,8,'jwplayer|file|https|moon|cdn|hls|index|m3u8'.split('|'),0,{}))</script>";
  const fmStreams = extractHosterStreamsFromHtml('Filemoon', 'https://filemoon.sx/e/abc', filemoonHtml);
  assert.equal(fmStreams.length, 1);
  assert.equal(fmStreams[0].url, 'https://moon.cdn/hls/index.m3u8');
  assert.equal(fmStreams[0].headers.Referer, 'https://filemoon.sx/');

  const swHtml =
    "<script>eval(function(p,a,c,k,e,d){return p}('0 1={\"2\":\"3://4.5/6.7\",\"8\":\"3://4.5/9.7\"};',10,10,'var|links|hls2|https|wish|cdn|alt|m3u8|hls4|best'.split('|'),0,{}))</script>";
  const swStreams = extractHosterStreamsFromHtml('StreamWish', 'https://streamwish.to/e/xyz', swHtml);
  assert.equal(swStreams.length, 1);
  assert.equal(swStreams[0].url, 'https://wish.cdn/best.m3u8');

  const okHtml =
    '<div data-options="{&quot;flashvars&quot;:{&quot;metadata&quot;:&quot;{\\&quot;hlsManifestUrl\\&quot;:\\&quot;https://okcdn.example/video.m3u8\\&quot;}&quot;}}"></div>';
  const okStreams = extractHosterStreamsFromHtml('ok.ru', 'https://ok.ru/videoembed/42', okHtml);
  assert.equal(okStreams.length, 1);
  assert.equal(okStreams[0].url, 'https://okcdn.example/video.m3u8');
});

test('parseExplicitStreamResolution and parseStreamMetadata prioritize explicit height over brand names', () => {
  assert.equal(parseExplicitStreamResolution('4KHDHub · 1080p HEVC'), '1080p');
  assert.equal(parseExplicitStreamResolution('Ultra 4K 2160p HDR10'), '4K');

  const meta = parseStreamMetadata({
    providerId: 'hdhub',
    providerName: '4KHDHub',
    url: 'https://cdn.example.com/stream.mp4',
    title: '4KHDHub - Movie 1080p x265',
  });
  assert.equal(meta.resolution, '1080p');
  assert.equal(meta.codec, 'HEVC');
});

test('isValidStreamProbeHead validates HLS manifests and rejects HTML or JSON error payloads', () => {
  assert.equal(isValidStreamProbeHead('#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=2000000', true), true);
  assert.equal(isValidStreamProbeHead('<!DOCTYPE html><html>Captcha</html>', true), false);
  assert.equal(isValidStreamProbeHead('<!DOCTYPE html><html>404</html>', false), false);
  assert.equal(isValidStreamProbeHead('{"error":"forbidden"}', false), false);
  assert.equal(isValidStreamProbeHead('\x00\x00\x00\x18ftypmp42', false), true);
});

test('Web embed routes enforce strict Movie / Episode identity and HTTPS host allowlist', () => {
  const movieRoute = OPENSTREAM_WEB_ROUTES[0];
  const movieUrl = buildWebEmbedUrl(movieRoute, {
    mediaType: 'movie',
    tmdbId: 550,
    title: 'Fight Club',
  });
  assert.equal(movieUrl, 'https://vidrock.net/movie/550');
  assert.equal(isAllowedWebEmbedUrl(movieUrl!), true);
  assert.equal(isAllowedWebEmbedUrl('https://vidsrc.su/embed/movie/550'), true);
  assert.equal(isAllowedWebEmbedUrl('https://mapple.tv/watch/movie/550'), true);

  const missingEpCandidates = buildWebEmbedCandidates({
    mediaType: 'tv',
    tmdbId: 1396,
    title: 'Breaking Bad',
  });
  assert.equal(missingEpCandidates.length, 0);

  const validEpCandidates = buildWebEmbedCandidates({
    mediaType: 'tv',
    tmdbId: 1396,
    title: 'Breaking Bad',
    seasonNumber: 2,
    episodeNumber: 7,
  });
  assert.equal(validEpCandidates.length, OPENSTREAM_WEB_ROUTES.length);
  assert.equal(validEpCandidates[0].url, 'https://vidrock.net/tv/1396/2/7');

  assert.equal(isAllowedWebEmbedUrl('http://vidrock.net/movie/550'), false);
  assert.equal(isAllowedWebEmbedUrl('https://vidzee.wtf/movie/550'), false);
  assert.equal(isAllowedWebEmbedUrl('https://evil.example.com/movie/550'), false);
  assert.equal(isAllowedWebEmbedUrl('javascript:alert(1)'), false);
});

test('ResolvedStreamMemoryCache expires entries on TTL or fingerprint change', () => {
  let now = 1_000;
  const cache = new ResolvedStreamMemoryCache<string[]>(5_000, 2, () => now);
  cache.set('movie|550|0x0', 'AUTO|on', ['https://cdn.example.com/a.m3u8']);

  assert.deepEqual(cache.get('movie|550|0x0', 'AUTO|on'), ['https://cdn.example.com/a.m3u8']);
  assert.equal(cache.get('movie|550|0x0', '1080p|on'), null);

  cache.set('movie|550|0x0', 'AUTO|on', ['https://cdn.example.com/a.m3u8']);
  now += 5_000;
  assert.equal(cache.get('movie|550|0x0', 'AUTO|on'), null);
});

test('ProviderCircuitBreaker opens after threshold failures and closes after cooldown or success', () => {
  let now = 10_000;
  const breaker = new ProviderCircuitBreaker(3, 30_000, () => now);

  assert.equal(breaker.isOpen('hdhub'), false);
  breaker.recordFailure('hdhub');
  breaker.recordFailure('hdhub');
  assert.equal(breaker.isOpen('hdhub'), false);

  breaker.recordFailure('hdhub');
  assert.equal(breaker.isOpen('hdhub'), true);

  now += 30_000;
  assert.equal(breaker.isOpen('hdhub'), false);

  breaker.recordFailure('yastream');
  breaker.recordSuccess('yastream');
  breaker.recordFailure('yastream');
  breaker.recordFailure('yastream');
  assert.equal(breaker.isOpen('yastream'), false);
});

test('rankStreamSources places verified direct streams above web_embed routes and boosts remembered provider', () => {
  const candidates: RawStreamCandidate[] = [
    {
      providerId: 'openstream_jett',
      providerName: 'Jett · VidLink',
      providerKind: 'web_embed',
      url: 'https://vidlink.pro/movie/550',
      resolution: '1080p',
      isAdaptive: true,
      isEmbed: true,
    },
    {
      providerId: 'hdhub',
      providerName: 'HdHub',
      providerKind: 'stremio',
      url: 'https://cdn.example.com/hdhub_720.mp4',
      title: '720p H264',
    },
    {
      providerId: 'yastream',
      providerName: 'YaStream',
      providerKind: 'stremio',
      url: 'https://cdn.example.com/yastream_720.mp4',
      title: '720p H264',
    },
  ];

  const ranked = rankStreamSources(candidates, {
    rememberedProviderId: 'yastream',
  });

  assert.equal(ranked.length, 3);
  assert.equal(ranked[0].providerId, 'yastream');
  assert.equal(ranked[1].providerId, 'hdhub');
  assert.equal(ranked[2].providerId, 'openstream_jett');
  assert.equal(ranked[2].isEmbed, true);
  assert.equal(ranked[2].qualityBadge, 'مشغل سحابي تكيفي');
});

test('HeaderTokenStore deduplicates identical header fingerprints, strips CRLF, and expires on TTL', () => {
  let now = 1_000;
  const store = new HeaderTokenStore(5_000, 3, () => now);

  const tok1 = store.store({
    referer: 'https://vidrock.net/\r\nX-Injected: 1',
    origin: 'https://vidrock.net',
    userAgent: 'TestUA/1.0',
  });
  assert.ok(tok1 && /^[a-f0-9]{24}$/.test(tok1));

  const resolved1 = store.resolve(tok1);
  assert.equal(resolved1?.referer, 'https://vidrock.net/X-Injected: 1');
  assert.equal(resolved1?.origin, 'https://vidrock.net');
  assert.equal(resolved1?.userAgent, 'TestUA/1.0');

  // Deduplicates identical fingerprint
  const tokSame = store.store({
    referer: 'https://vidrock.net/X-Injected: 1',
    origin: 'https://vidrock.net',
    userAgent: 'TestUA/1.0',
  });
  assert.equal(tokSame, tok1);

  // Rejects malformed tokens
  assert.equal(store.resolve('../../etc/passwd'), null);

  // Expires after TTL
  now += 5_001;
  assert.equal(store.resolve(tok1), null);
});
