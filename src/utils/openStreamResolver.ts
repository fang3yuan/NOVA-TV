/**
 * OpenStream-inspired Stream Resolution, Hoster Extraction, Range Verification & Circuit Breaker
 * Adapted from Ivorisnoob/OpenStream (MIT License, Copyright (c) 2026 Ivor).
 */

import type { CanonicalMediaTarget, RawStreamCandidate } from './findAndPlay';

export interface OpenStreamWebRoute {
  id: string;
  name: string;
  descriptionAr: string;
  priority: number;
  movieUrl: string;
  tvUrl: string;
}

export interface OpenStreamStremioPreset {
  id: string;
  name: string;
  descriptionAr: string;
  manifestUrl: string;
  language: string;
  tags: string[];
}

export const OPENSTREAM_STREMIO_PRESETS: OpenStreamStremioPreset[] = [
  {
    id: 'hdhub',
    name: 'HdHub',
    descriptionAr: 'مصادر مباشرة للأفلام والمسلسلات بجودات تصل إلى 1080p و 4K',
    manifestUrl:
      'https://hdhub.thevolecitor.qzz.io/eyJ0b3Jib3giOiJ1bnNldCIsInF1YWxpdGllcyI6IjIxNjBwLDEwODBwLDcyMHAiLCJzb3J0IjoiZGVzYyJ9/manifest.json',
    language: 'متعدد اللغات',
    tags: ['أفلام', 'مسلسلات', '4K'],
  },
];

export const OPENSTREAM_WEB_ROUTES: OpenStreamWebRoute[] = [
  {
    id: 'phoenix',
    name: 'Phoenix · VidRock',
    descriptionAr: 'بث HLS تكيفي سريع مع دعم الترجمة للأفلام والحلقات',
    priority: 1,
    movieUrl: 'https://vidrock.net/movie/{tmdbId}',
    tvUrl: 'https://vidrock.net/tv/{tmdbId}/{season}/{episode}',
  },
  {
    id: 'yoru',
    name: 'Yoru · VidSrc',
    descriptionAr: 'سيرفر استخراج مباشر متعدد الجودات للأفلام والمسلسلات',
    priority: 2,
    movieUrl: 'https://vidsrc.su/embed/movie/{tmdbId}',
    tvUrl: 'https://vidsrc.su/embed/tv/{tmdbId}/{season}/{episode}',
  },
  {
    id: 'omen',
    name: 'Omen · Mapple',
    descriptionAr: 'بث مباشر بدقة 1080p لأحدث الأفلام والأعمال',
    priority: 3,
    movieUrl: 'https://mapple.tv/watch/movie/{tmdbId}',
    tvUrl: 'https://mapple.tv/watch/tv/{tmdbId}/{season}/{episode}',
  },
  {
    id: 'jett',
    name: 'Jett · VidLink',
    descriptionAr: 'مشغل سحابي تكيفي مع ترجمات متعددة',
    priority: 4,
    movieUrl: 'https://vidlink.pro/movie/{tmdbId}',
    tvUrl: 'https://vidlink.pro/tv/{tmdbId}/{season}/{episode}',
  },
  {
    id: 'sage',
    name: 'Sage · Videasy',
    descriptionAr: 'تغطية واسعة للأفلام والمسلسلات مع دعم الترجمة',
    priority: 5,
    movieUrl: 'https://player.videasy.net/movie/{tmdbId}',
    tvUrl: 'https://player.videasy.net/tv/{tmdbId}/{season}/{episode}',
  },
  {
    id: 'sova',
    name: 'Sova · VidFast',
    descriptionAr: 'سيرفر سريع للإصدارات الحديثة والحلقات الجديدة',
    priority: 6,
    movieUrl: 'https://vidfast.pro/movie/{tmdbId}?autoPlay=true',
    tvUrl: 'https://vidfast.pro/tv/{tmdbId}/{season}/{episode}?autoPlay=true',
  },
];

export const ALLOWED_EMBED_HOSTS = new Set<string>([
  'vidrock.net',
  'vidsrc.su',
  'mapple.tv',
  'mapple.fun',
  'vidlink.pro',
  'player.videasy.net',
  'player.videasy.to',
  'vidfast.pro',
  'vidfast.vc',
  'www.2embed.cc',
  'vidsrc.wtf',
  'spencerdevs.xyz',
]);

export function isAllowedWebEmbedUrl(rawUrl: string): boolean {
  try {
    const u = new URL(rawUrl);
    return u.protocol === 'https:' && ALLOWED_EMBED_HOSTS.has(u.hostname.toLowerCase());
  } catch {
    return false;
  }
}

export function buildWebEmbedUrl(
  route: OpenStreamWebRoute,
  target: CanonicalMediaTarget,
): string | null {
  if (!target.tmdbId || target.tmdbId <= 0) return null;

  if (target.mediaType === 'tv') {
    const season = target.seasonNumber;
    const episode = target.episodeNumber;
    if (!season || season <= 0 || !episode || episode <= 0) {
      return null;
    }
    return route.tvUrl
      .replace('{tmdbId}', String(target.tmdbId))
      .replace('{imdbId}', (target.imdbId || '').trim())
      .replace('{season}', String(season))
      .replace('{episode}', String(episode));
  }

  return route.movieUrl
    .replace('{tmdbId}', String(target.tmdbId))
    .replace('{imdbId}', (target.imdbId || '').trim());
}

export function buildWebEmbedCandidates(target: CanonicalMediaTarget): RawStreamCandidate[] {
  const results: RawStreamCandidate[] = [];
  for (const route of OPENSTREAM_WEB_ROUTES) {
    const url = buildWebEmbedUrl(route, target);
    if (!url) continue;
    results.push({
      id: `openstream_embed_${route.id}_${target.mediaType}_${target.tmdbId}_${target.seasonNumber || 0}_${target.episodeNumber || 0}`,
      providerId: `openstream_${route.id}`,
      providerName: route.name,
      providerKind: 'web_embed',
      url,
      title: `${route.name} — تشغيل سحابي تلقائي`,
      description: route.descriptionAr,
      resolution: '1080p',
      isAdaptive: true,
      isDirectPlayable: true,
      isEmbed: true,
      isVerifiedPlayable: true,
      reliabilityScore: Math.max(5, 35 - route.priority * 3),
    });
  }
  return results;
}

/**
 * Dean Edwards' p.a.c.k.e.r. unpacker ported from OpenStream PackerUnpacker.kt (MIT).
 */
export function unpackPackerScript(js: string): string {
  const packedMatch = js.match(/\}\('([\s\S]*)',\s*(\d+),\s*(\d+),\s*'([^']*)'\.split\('\|'\)/);
  if (!packedMatch) return js;

  const [, rawPayload, radixRaw, countRaw, wordsRaw] = packedMatch;
  const radix = Number.parseInt(radixRaw, 10);
  const count = Number.parseInt(countRaw, 10);
  if (!Number.isFinite(radix) || radix < 2 || radix > 62 || !Number.isFinite(count)) return js;

  const words = wordsRaw.split('|');
  const encodeToken = (n: number): string => {
    const prefix = n < radix ? '' : encodeToken(Math.floor(n / radix));
    const digit = n % radix;
    const suffix = digit > 35 ? String.fromCharCode(digit + 29) : digit.toString(36);
    return prefix + suffix;
  };

  const dict = new Map<string, string>();
  for (let i = 0; i < count; i += 1) {
    const word = words[i];
    const key = encodeToken(i);
    dict.set(key, word && word.length > 0 ? word : key);
  }

  return rawPayload.replace(/\\'/g, "'").replace(/\b\w+\b/g, (token) => dict.get(token) ?? token);
}

export type HosterFamily =
  | 'Filemoon'
  | 'StreamWish'
  | 'VidHide'
  | 'Voe'
  | 'Mp4Upload'
  | 'Vidmoly'
  | 'ok.ru';

const HOSTER_DOMAINS: Array<{ family: HosterFamily; domains: string[] }> = [
  {
    family: 'Filemoon',
    domains: ['filemoon', 'moonplayer', 'kerapoxy', 'bf0skv', 'fmoonembed', 'moflix', 'cinegrab'],
  },
  {
    family: 'StreamWish',
    domains: [
      'streamwish', 'wishembed', 'swdyu', 'wishfast', 'sfastwish', 'strwish',
      'playerwish', 'hlswish', 'awish', 'dwish', 'embedwish', 'mwish',
      'flaswish', 'obeywish', 'cdnwish', 'asnwish', 'jodwish', 'streamhg',
      'dhcplay', 'hglink',
    ],
  },
  {
    family: 'VidHide',
    domains: [
      'vidhide', 'filelions', 'alions', 'dlions', 'mlions', 'vidhidepro',
      'vidhidevip', 'vidhidefast', 'ryderjet', 'smoothpre', 'movearnpre',
      'dinisglows', 'mivalyo', 'dintezuvio',
    ],
  },
  {
    family: 'Voe',
    domains: [
      'voe.sx', 'voe-', 'voeun', 'voeunblock', 'tubelessceliolymph',
      'maxfinishseveral', 'crystaltreatmenteast', 'graceaddresscommunity',
      'christopheruntilpoint', 'launchreliantcleaverriver', 'jennifercertaindevelopment',
    ],
  },
  { family: 'Mp4Upload', domains: ['mp4upload'] },
  { family: 'Vidmoly', domains: ['vidmoly'] },
  { family: 'ok.ru', domains: ['ok.ru', 'odnoklassniki'] },
];

export function detectSupportedHoster(rawUrl: string): HosterFamily | null {
  try {
    const host = new URL(rawUrl).hostname.toLowerCase();
    for (const entry of HOSTER_DOMAINS) {
      if (entry.domains.some((d) => host.includes(d))) return entry.family;
    }
    return null;
  } catch {
    return null;
  }
}

function decodeBase64Utf8(b64: string): string {
  if (typeof Buffer !== 'undefined') {
    return Buffer.from(b64, 'base64').toString('utf8');
  }
  return atob(b64);
}

export function decodeVoePayload(encoded: string): string | null {
  try {
    const rot13 = encoded.replace(/[a-zA-Z]/g, (ch) => {
      const base = ch <= 'Z' ? 65 : 97;
      return String.fromCharCode(((ch.charCodeAt(0) - base + 13) % 26) + base);
    });
    const junkMarkers = ['@$','^^','~@','%?','*~','!!','#&'];
    const cleaned = junkMarkers.reduce((acc, m) => acc.split(m).join(''), rot13);
    const step1 = decodeBase64Utf8(cleaned);
    const shifted = Array.from(step1)
      .map((c) => String.fromCharCode(c.charCodeAt(0) - 3))
      .reverse()
      .join('');
    const parsed = JSON.parse(decodeBase64Utf8(shifted)) as {
      source?: string;
      direct_access_url?: string;
    };
    const found = parsed.source || parsed.direct_access_url || '';
    return found.startsWith('http') ? found : null;
  } catch {
    return null;
  }
}

function findPackedBlock(html: string): string {
  const m = html.match(/eval\(function\(p,a,c,k,e,[dr]\)[\s\S]*?\.split\('\|'\)[^<]*/);
  return m ? m[0] : html;
}

function resolveMaybeRelative(fileUrl: string, pageUrl: string): string {
  if (fileUrl.startsWith('http://') || fileUrl.startsWith('https://')) return fileUrl;
  try {
    return new URL(fileUrl, pageUrl).toString();
  } catch {
    return fileUrl;
  }
}

export interface ExtractedHosterStream {
  url: string;
  host: HosterFamily;
  isHls: boolean;
  headers: Record<string, string>;
}

/**
 * Pure extractor for hoster embed HTML (Filemoon, StreamWish, VidHide, Voe, Mp4Upload, Vidmoly, ok.ru).
 */
export function extractHosterStreamsFromHtml(
  family: HosterFamily,
  pageUrl: string,
  html: string,
): ExtractedHosterStream[] {
  const origin = (() => {
    try {
      const u = new URL(pageUrl);
      return `${u.protocol}//${u.host}`;
    } catch {
      return pageUrl;
    }
  })();

  const defaultHeaders: Record<string, string> = {
    Referer: `${origin}/`,
    Origin: origin,
  };

  if (family === 'Filemoon') {
    const unpacked = unpackPackerScript(findPackedBlock(html));
    const m = unpacked.match(/file\s*:\s*"([^"]+)"/);
    if (!m?.[1]) return [];
    const url = resolveMaybeRelative(m[1], pageUrl);
    return [{ url, host: family, isHls: url.includes('.m3u8'), headers: defaultHeaders }];
  }

  if (family === 'StreamWish' || family === 'VidHide') {
    const unpacked = unpackPackerScript(findPackedBlock(html));
    const links: Record<string, string> = {};
    for (const m of unpacked.matchAll(/"(hls\d)"\s*:\s*"([^"]+)"/g)) {
      links[m[1]] = m[2];
    }
    const candidate =
      links.hls4 ||
      links.hls2 ||
      links.hls3 ||
      unpacked.match(/file\s*:\s*"([^"]+\.m3u8[^"]*)"/)?.[1];
    if (!candidate) return [];
    const url = resolveMaybeRelative(candidate, pageUrl);
    return [{ url, host: family, isHls: url.includes('.m3u8'), headers: defaultHeaders }];
  }

  if (family === 'Voe') {
    const hlsMatch = html.match(/['"]hls['"]\s*:\s*['"]([^'"]+)['"]/);
    if (hlsMatch?.[1]) {
      const val = hlsMatch[1].startsWith('http') ? hlsMatch[1] : (() => {
        try {
          return decodeBase64Utf8(hlsMatch[1]);
        } catch {
          return '';
        }
      })();
      if (val.startsWith('http')) {
        return [{ url: val, host: family, isHls: val.includes('.m3u8'), headers: defaultHeaders }];
      }
    }
    const jsonTag = html.match(/<script type="application\/json">\s*\["?([\s\S]*?)"?\]\s*<\/script>/);
    const decoded = jsonTag?.[1] ? decodeVoePayload(jsonTag[1]) : null;
    return decoded
      ? [{ url: decoded, host: family, isHls: decoded.includes('.m3u8'), headers: defaultHeaders }]
      : [];
  }

  if (family === 'Mp4Upload') {
    const unpacked = unpackPackerScript(findPackedBlock(html));
    const src = unpacked.match(/src\s*:\s*"(https?:\/\/[^"]+\.mp4[^"]*)"/)?.[1];
    return src
      ? [{ url: src, host: family, isHls: false, headers: { Referer: 'https://www.mp4upload.com/' } }]
      : [];
  }

  if (family === 'Vidmoly') {
    const unpacked = unpackPackerScript(findPackedBlock(html));
    const file = unpacked.match(/file\s*:\s*"([^"]+\.m3u8[^"]*)"/)?.[1];
    return file
      ? [{ url: file, host: family, isHls: true, headers: defaultHeaders }]
      : [];
  }

  if (family === 'ok.ru') {
    const optAttr = html.match(/data-options="([^"]+)"/)?.[1];
    if (!optAttr) return [];
    try {
      const unescaped = optAttr
        .replace(/&quot;/g, '"')
        .replace(/&#34;/g, '"')
        .replace(/&apos;/g, "'")
        .replace(/&#39;/g, "'")
        .replace(/&lt;/g, '<')
        .replace(/&gt;/g, '>')
        .replace(/&amp;/g, '&');
      const opts = JSON.parse(unescaped) as { flashvars?: { metadata?: string | Record<string, unknown> } };
      const rawMeta = opts?.flashvars?.metadata;
      const meta = (typeof rawMeta === 'string' ? JSON.parse(rawMeta) : rawMeta) as {
        hlsManifestUrl?: string;
        videos?: Array<{ name?: string; url?: string }>;
      };
      if (meta?.hlsManifestUrl?.startsWith('http')) {
        return [{ url: meta.hlsManifestUrl, host: family, isHls: true, headers: { Referer: 'https://ok.ru/' } }];
      }
      const order = ['mobile', 'lowest', 'low', 'sd', 'hd', 'full'];
      const best = (meta?.videos || [])
        .filter((v) => v.url?.startsWith('http'))
        .sort((a, b) => order.indexOf(b.name || '') - order.indexOf(a.name || ''))[0];
      if (best?.url) {
        return [{ url: best.url, host: family, isHls: false, headers: { Referer: 'https://ok.ru/' } }];
      }
    } catch {
      return [];
    }
  }

  return [];
}

/**
 * OpenStream StremioAddonProvider qualityOf rule:
 * Explicit height ("1080p", "2160p") wins over brand words like "4K" inside addon titles ("4KHDHub 1080p").
 */
export function parseExplicitStreamResolution(text: string): '4K' | '1080p' | '720p' | '480p' | 'SD' {
  const heightMatch = text.match(/(?:^|\D)(2160|1440|1080|720|480|360)p/i);
  if (heightMatch) {
    const h = Number.parseInt(heightMatch[1], 10);
    if (h >= 2160) return '4K';
    if (h >= 1080) return '1080p';
    if (h >= 720) return '720p';
    return '480p';
  }
  if (/\b(4k|uhd)\b/i.test(text)) return '4K';
  if (/\b(fhd|full.?hd)\b/i.test(text)) return '1080p';
  if (/\bhd\b/i.test(text)) return '720p';
  if (/\bsd\b/i.test(text)) return '480p';
  return 'SD';
}

/**
 * OpenStream 16-byte range check: rejects HTML error/captcha pages and JSON error bodies.
 */
export function isValidStreamProbeHead(headText: string, isHls: boolean): boolean {
  const trimmed = headText.trimStart();
  if (!trimmed) return false;
  if (isHls) return trimmed.startsWith('#EXTM3U');
  if (trimmed.startsWith('<') || trimmed.startsWith('{') || trimmed.startsWith('[')) {
    return false;
  }
  return true;
}

/**
 * Short-TTL resolved stream cache & provider circuit breaker inspired by OpenStream.
 */
export class ResolvedStreamMemoryCache<T> {
  private readonly store = new Map<string, { fingerprint: string; value: T; storedAtMs: number }>();

  constructor(
    private readonly ttlMs = 10 * 60_000,
    private readonly maxEntries = 24,
    private readonly nowMs: () => number = () => Date.now(),
  ) {}

  get(cacheKey: string, fingerprint: string): T | null {
    const hit = this.store.get(cacheKey);
    if (!hit) return null;
    const age = this.nowMs() - hit.storedAtMs;
    if (hit.fingerprint !== fingerprint || age < 0 || age >= this.ttlMs) {
      this.store.delete(cacheKey);
      return null;
    }
    return hit.value;
  }

  set(cacheKey: string, fingerprint: string, value: T): void {
    if (this.store.size >= this.maxEntries) {
      const oldestKey = this.store.keys().next().value;
      if (oldestKey) this.store.delete(oldestKey);
    }
    this.store.set(cacheKey, { fingerprint, value, storedAtMs: this.nowMs() });
  }

  clear(): void {
    this.store.clear();
  }
}

export class ProviderCircuitBreaker {
  private readonly failures = new Map<string, number>();
  private readonly openedAt = new Map<string, number>();

  constructor(
    private readonly threshold = 3,
    private readonly cooldownMs = 60_000,
    private readonly nowMs: () => number = () => Date.now(),
  ) {}

  isOpen(providerId: string): boolean {
    const opened = this.openedAt.get(providerId);
    if (opened === undefined) return false;
    if (this.nowMs() - opened >= this.cooldownMs) {
      this.openedAt.delete(providerId);
      this.failures.delete(providerId);
      return false;
    }
    return true;
  }

  recordSuccess(providerId: string): void {
    this.failures.delete(providerId);
    this.openedAt.delete(providerId);
  }

  recordFailure(providerId: string): void {
    const next = (this.failures.get(providerId) || 0) + 1;
    this.failures.set(providerId, next);
    if (next >= this.threshold) {
      this.openedAt.set(providerId, this.nowMs());
    }
  }
}
