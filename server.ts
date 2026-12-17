import dotenv from 'dotenv';
import dns from 'node:dns/promises';
import net from 'node:net';
import express, { Request, Response } from 'express';
import path from 'path';
import { fileURLToPath } from 'url';
import {
  buildCanonicalIds,
  isArabicChannelPreview,
  matchesArabicChannelHint,
  type RawStreamCandidate,
} from './src/utils/findAndPlay';
import {
  detectSupportedHoster,
  extractHosterStreamsFromHtml,
  isValidStreamProbeHead,
  OPENSTREAM_STREMIO_PRESETS,
  parseExplicitStreamResolution,
} from './src/utils/openStreamResolver';
import {
  extractDirectStreamsFromRoutes,
  fetchOpenStreamSubtitles,
  streamHeaderTokenStore,
} from './serverStreamExtractor';

dotenv.config();

const __filename = fileURLToPath(import.meta.url);
const __dirname = path.dirname(__filename);

const PORT = 3000;
const TMDB_BASE_URL = 'https://api.themoviedb.org/3';
const TMDB_IMAGE_BASE = 'https://image.tmdb.org/t/p';
const OPENSUBTITLES_BASE_URL = 'https://api.opensubtitles.com/api/v1';
const MAX_M3U_BYTES = 15 * 1024 * 1024; // 15 MB cap for huge playlists like index.m3u

type IptvCategory =
  | 'Sports'
  | 'News'
  | 'Movies'
  | 'Series'
  | 'Entertainment'
  | 'Kids'
  | 'Music'
  | 'Documentary'
  | 'Other';

const IPTV_ORG_PRESETS: Array<{
  sourceId: string;
  name: string;
  url: string;
  categoryHint: IptvCategory | null;
  description: string;
}> = [
  {
    sourceId: 'iptv_org_sports',
    name: 'IPTV-org · Sports',
    url: 'https://iptv-org.github.io/iptv/categories/sports.m3u',
    categoryHint: 'Sports',
    description: 'Publicly listed international sports channels',
  },
  {
    sourceId: 'iptv_org_news',
    name: 'IPTV-org · News',
    url: 'https://iptv-org.github.io/iptv/categories/news.m3u',
    categoryHint: 'News',
    description: 'Global news & current affairs broadcasts',
  },
  {
    sourceId: 'iptv_org_movies',
    name: 'IPTV-org · Movies',
    url: 'https://iptv-org.github.io/iptv/categories/movies.m3u',
    categoryHint: 'Movies',
    description: 'Publicly accessible cinema & film channels',
  },
  {
    sourceId: 'iptv_org_series',
    name: 'IPTV-org · Series',
    url: 'https://iptv-org.github.io/iptv/categories/series.m3u',
    categoryHint: 'Series',
    description: 'Drama & episodic series channels',
  },
  {
    sourceId: 'iptv_org_entertainment',
    name: 'IPTV-org · Entertainment',
    url: 'https://iptv-org.github.io/iptv/categories/entertainment.m3u',
    categoryHint: 'Entertainment',
    description: 'General entertainment & variety channels',
  },
  {
    sourceId: 'iptv_org_kids',
    name: 'IPTV-org · Kids',
    url: 'https://iptv-org.github.io/iptv/categories/kids.m3u',
    categoryHint: 'Kids',
    description: 'Family-friendly animation & youth channels',
  },
  {
    sourceId: 'iptv_org_arabic',
    name: 'IPTV-org · Arabic',
    url: 'https://iptv-org.github.io/iptv/languages/ara.m3u',
    categoryHint: null,
    description: 'Arabic-language channels across categories',
  },
  {
    sourceId: 'iptv_org_full',
    name: 'IPTV-org · Full Index',
    url: 'https://iptv-org.github.io/iptv/index.m3u',
    categoryHint: null,
    description: 'Complete public catalog (large playlist)',
  },
];

function isPrivateOrBlockedIp(ip: string): boolean {
  const version = net.isIP(ip);
  if (version === 4) {
    const octets = ip.split('.').map((n) => Number.parseInt(n, 10));
    if (octets.length !== 4 || octets.some(Number.isNaN)) return true;
    const [a, b] = octets;
    if (a === 0 || a === 10 || a === 127) return true;
    if (a === 169 && b === 254) return true;
    if (a === 172 && b >= 16 && b <= 31) return true;
    if (a === 192 && b === 168) return true;
    if (a === 100 && b >= 64 && b <= 127) return true;
    if (a >= 224) return true;
    return false;
  }
  if (version === 6) {
    const norm = ip.toLowerCase();
    if (
      norm === '::1' ||
      norm === '::' ||
      norm.startsWith('fc') ||
      norm.startsWith('fd') ||
      norm.startsWith('fe80') ||
      norm.startsWith('::ffff:127.') ||
      norm.startsWith('::ffff:10.') ||
      norm.startsWith('::ffff:192.168.') ||
      norm.startsWith('::ffff:169.254.')
    ) {
      return true;
    }
    return false;
  }
  return true;
}

async function assertSafePublicHttpUrl(rawUrl: string, label = 'URL'): Promise<URL> {
  let parsed: URL;
  try {
    parsed = new URL(rawUrl);
  } catch {
    throw new Error(`Invalid ${label} format.`);
  }

  if (parsed.protocol !== 'http:' && parsed.protocol !== 'https:') {
    throw new Error(`Only http:// and https:// ${label}s are permitted.`);
  }
  if (parsed.username || parsed.password) {
    throw new Error(`${label}s with embedded credentials are not permitted.`);
  }

  const host = parsed.hostname.toLowerCase();
  if (
    !host ||
    host === 'localhost' ||
    host.endsWith('.localhost') ||
    host.endsWith('.local') ||
    host.endsWith('.internal')
  ) {
    throw new Error('Local or internal hostnames are blocked for security.');
  }

  if (net.isIP(host)) {
    if (isPrivateOrBlockedIp(host)) {
      throw new Error('Private or loopback IP addresses are blocked.');
    }
    return parsed;
  }

  const records = await dns.lookup(host, { all: true });
  if (!records.length || records.some((rec) => isPrivateOrBlockedIp(rec.address))) {
    throw new Error(`Target ${label} host resolved to a restricted network range.`);
  }

  return parsed;
}

function normalizeIptvCategory(
  rawGroup: string,
  channelName: string,
  fallbackHint: IptvCategory | null = null
): IptvCategory {
  const combined = `${rawGroup} ${channelName}`.toLowerCase();
  if (/sport|football|soccer|racing|tennis|nba|ufc|cricket|رياض/.test(combined)) return 'Sports';
  if (/news|أخبار|اخبار|weather|cnbc|bloomberg|cnn|jazeera|alarabiya/.test(combined)) return 'News';
  if (/movie|cinema|film|أفلام|افلام|mbc2|rotana cinema/.test(combined)) return 'Movies';
  if (/series|drama|مسلسلات|sitcom|novela/.test(combined)) return 'Series';
  if (/kid|cartoon|anime|children|junior|spacetoon|أطفال|اطفال/.test(combined)) return 'Kids';
  if (/music|mtv|hits|mazzika|موسيقى|اغاني|أغاني|radio/.test(combined)) return 'Music';
  if (/doc|history|science|nature|wildlife|discovery|natgeo|وثائق/.test(combined)) return 'Documentary';
  if (/entertain|general|variety|culture|lifestyle|cooking|travel|mbc|dubai|ترفيه/.test(combined)) {
    return 'Entertainment';
  }
  if (fallbackHint && fallbackHint !== 'Other') return fallbackHint;
  return 'Other';
}

function findExtInfTitleComma(line: string): number {
  let inDouble = false;
  let inSingle = false;
  for (let i = 0; i < line.length; i++) {
    const ch = line[i];
    if (ch === '"' && !inSingle) inDouble = !inDouble;
    else if (ch === "'" && !inDouble) inSingle = !inSingle;
    else if (ch === ',' && !inDouble && !inSingle) return i;
  }
  return -1;
}

function parseAttributes(header: string): Record<string, string> {
  const attrs: Record<string, string> = {};
  const regex = /([a-zA-Z0-9_-]+)=["']([^"']*)["']/g;
  let match: RegExpExecArray | null;
  while ((match = regex.exec(header)) !== null) {
    attrs[match[1].toLowerCase()] = match[2];
  }
  return attrs;
}

function extractCountryFromTvgId(tvgId: string): string {
  const beforeAt = tvgId.split('@')[0].trim();
  const dotIdx = beforeAt.lastIndexOf('.');
  if (dotIdx < 0) return '';
  const suffix = beforeAt.slice(dotIdx + 1).trim();
  return /^[a-zA-Z]{2}$/.test(suffix) ? suffix.toUpperCase() : '';
}

function parseM3uPlaylist(
  rawText: string,
  sourceId: string,
  sourceName: string,
  categoryHint: IptvCategory | null = null,
  languageHint: string | null = null
) {
  const lines = rawText.split(/\r?\n/);
  let epgUrl: string | null = null;
  const byUrl = new Map<string, any>();
  let totalEntriesSeen = 0;

  let pendingTvgId = '';
  let pendingTvgName = '';
  let pendingLogo: string | null = null;
  let pendingGroup = '';
  let pendingLanguage = '';
  let pendingCountry = '';
  let pendingTitle = '';
  let pendingUserAgent: string | null = null;

  const resetPending = () => {
    pendingTvgId = '';
    pendingTvgName = '';
    pendingLogo = null;
    pendingGroup = '';
    pendingLanguage = '';
    pendingCountry = '';
    pendingTitle = '';
    pendingUserAgent = null;
  };

  for (const rawLine of lines) {
    const line = rawLine.trim().replace(/^\uFEFF/, '');
    if (!line) continue;

    if (line.toUpperCase().startsWith('#EXTM3U')) {
      const attrs = parseAttributes(line);
      const epg = attrs['url-tvg'] || attrs['x-tvg-url'] || attrs['tvg-url'];
      if (epg) epgUrl = epg.split(',')[0].trim();
    } else if (line.toUpperCase().startsWith('#EXTINF:')) {
      resetPending();
      const commaIdx = findExtInfTitleComma(line);
      const meta = commaIdx >= 0 ? line.slice(0, commaIdx) : line;
      const title = commaIdx >= 0 ? line.slice(commaIdx + 1).trim() : '';
      const attrs = parseAttributes(meta);

      pendingTvgId = (attrs['tvg-id'] || '').trim();
      pendingTvgName = (attrs['tvg-name'] || '').trim();
      const logo = (attrs['tvg-logo'] || '').trim();
      pendingLogo = /^https?:\/\//i.test(logo) ? logo : null;
      pendingGroup = (attrs['group-title'] || '').trim();
      pendingLanguage = (attrs['tvg-language'] || attrs['language'] || '').trim();
      pendingCountry =
        (attrs['tvg-country'] || attrs['country'] || '').trim() ||
        extractCountryFromTvgId(pendingTvgId);
      pendingUserAgent = (attrs['http-user-agent'] || '').trim() || null;
      pendingTitle = title || pendingTvgName;
    } else if (line.toUpperCase().startsWith('#EXTGRP:')) {
      const grp = line.slice(line.indexOf(':') + 1).trim();
      if (grp) pendingGroup = grp;
    } else if (line.toUpperCase().startsWith('#EXTVLCOPT:')) {
      const opt = line.slice(line.indexOf(':') + 1).trim();
      if (opt.toLowerCase().startsWith('http-user-agent=')) {
        pendingUserAgent = opt.slice(opt.indexOf('=') + 1).trim() || null;
      }
    } else if (!line.startsWith('#')) {
      if (!/^https?:\/\//i.test(line)) {
        resetPending();
        continue;
      }
      totalEntriesSeen++;
      const name = pendingTitle || pendingTvgName || line.split('/').pop()?.split('?')[0] || 'Live Channel';
      const category = normalizeIptvCategory(pendingGroup, name, categoryHint);
      const resolvedLanguage =
        pendingLanguage ||
        (languageHint && languageHint !== 'Multi' && languageHint !== 'Global' ? languageHint : 'Unspecified');
      const key = `${sourceId}::${line}`;
      const existing = byUrl.get(line);

      if (!existing) {
        byUrl.set(line, {
          channelKey: key,
          sourceId,
          sourceName,
          tvgId: pendingTvgId,
          name,
          logoUrl: pendingLogo,
          streamUrl: line,
          category,
          rawGroupTitle: pendingGroup || category,
          language: resolvedLanguage,
          country: pendingCountry || 'Global',
          userAgent: pendingUserAgent,
          epgNowTitle: null,
          epgNowWindow: null,
        });
      } else {
        byUrl.set(line, {
          ...existing,
          tvgId: existing.tvgId || pendingTvgId,
          logoUrl: existing.logoUrl || pendingLogo,
          language: existing.language === 'Unspecified' ? resolvedLanguage : existing.language,
          country: existing.country === 'Global' ? pendingCountry || 'Global' : existing.country,
          userAgent: existing.userAgent || pendingUserAgent,
        });
      }
      resetPending();
    }
  }

  const channels = Array.from(byUrl.values());
  return {
    epgUrl,
    channels,
    totalEntriesSeen,
    duplicatesRemoved: Math.max(0, totalEntriesSeen - channels.length),
  };
}

const INTERNATIONAL_FLAGSHIPS = [
  'fifa+', 'red bull', 'olympic', 'eurosport', 'nba', 'ufc', 'motorsport', 'tennis channel',
  'bbc news', 'bbc world', 'cnn', 'bloomberg', 'cnbc', 'euronews', 'france 24', 'dw ', 'reuters', 'nhk world', 'al jazeera english',
  'plex', 'pluto', 'rakuten', 'filmrise', 'popcornflix', 'zee', 'axn',
  'national geographic', 'nasa', 'discovery', 'love nature', 'curiosity', 'history', 'smithsonian',
  'cartoon network', 'nickelodeon', 'pbs kids', 'disney', 'babytv', 'moonbug', 'boomerang',
  'trace', 'vevo', 'stingray', 'mtv', 'deluxe music',
];

function isArabicPreviewChannel(ch: any, sourceId: string): boolean {
  return isArabicChannelPreview({
    sourceId: ch?.sourceId || sourceId,
    name: ch?.name || '',
    language: ch?.language || '',
    country: ch?.country || '',
    rawGroupTitle: ch?.rawGroupTitle || '',
  });
}

function curateIptvChannels(channels: any[], sourceId: string): any[] {
  const normalized = channels.map((ch) =>
    isArabicPreviewChannel(ch, sourceId) && (!ch.language || ch.language === 'Unspecified')
      ? { ...ch, language: 'Arabic' }
      : ch
  );
  if (!sourceId.startsWith('iptv_org_')) return normalized;

  const filtered = normalized.filter((ch) => {
    const lowerName = (ch.name || '').toLowerCase();
    const lowerGroup = (ch.rawGroupTitle || '').toLowerCase();
    if (/\[(geo-blocked|not 24\/7|offline)\]|\(geo-blocked\)|\(not 24\/7\)|\bradio\b|\bfm\b|إذاعة|اذاعة|راديو/.test(lowerName)) {
      return false;
    }
    if (/radio|shop|adult|xxx/.test(lowerGroup)) return false;
    return true;
  });

  const bestByName = new Map<string, { ch: any; score: number }>();
  for (const ch of filtered) {
    const baseName = (ch.name || '')
      .replace(/\s*(\((?:1080p|720p|576p|540p|480p|360p|240p|sd|hd|4k)\)|\[[^\]]*]|\b(?:hd|sd|fhd|uhd|4k)\b|\+1)/gi, ' ')
      .replace(/\s+/g, ' ')
      .trim()
      .toLowerCase();

    const lower = (ch.name || '').toLowerCase();
    let score = 0;
    if (isArabicPreviewChannel(ch, sourceId)) score += 160;
    if (matchesArabicChannelHint(ch.name || '')) score += 140;
    if (INTERNATIONAL_FLAGSHIPS.some((kw) => lower.includes(kw))) score += 95;
    if (/^https:\/\//i.test(ch.streamUrl || '')) score += 30;
    if (ch.logoUrl) score += 20;
    if (ch.tvgId) score += 10;
    if (ch.category !== 'Other') score += 15;
    if (/1080|\bhd\b/i.test(lower)) score += 12;
    else if (/720/i.test(lower)) score += 8;

    const existing = bestByName.get(baseName);
    if (!existing || score > existing.score) {
      bestByName.set(baseName, { ch, score });
    }
  }

  const ranked = Array.from(bestByName.values())
    .sort((a, b) => b.score - a.score)
    .map((entry) => entry.ch);

  if (sourceId === 'iptv_org_arabic') {
    const picked: any[] = [];
    const seenKeys = new Set<string>();
    const perCat: Record<string, number> = {};
    const overflow: any[] = [];

    for (const ch of ranked) {
      if (picked.length >= 120) break;
      const cap = ch.category === 'Other' ? 12 : 16;
      const count = perCat[ch.category] || 0;
      if (count < cap) {
        perCat[ch.category] = count + 1;
        seenKeys.add(ch.channelKey);
        picked.push(ch);
      } else {
        overflow.push(ch);
      }
    }
    for (const ch of overflow) {
      if (picked.length >= 120) break;
      if (ch.category === 'Other' || seenKeys.has(ch.channelKey)) continue;
      seenKeys.add(ch.channelKey);
      picked.push(ch);
    }
    return picked;
  }

  if (sourceId === 'iptv_org_full') {
    const arabicList = ranked.filter((ch) => isArabicPreviewChannel(ch, sourceId));
    const intlList = ranked.filter((ch) => !isArabicPreviewChannel(ch, sourceId));
    const picked: any[] = [];
    const perCatArabic: Record<string, number> = {};
    for (const ch of arabicList) {
      const cap = ch.category === 'Other' ? 10 : 14;
      const count = perCatArabic[ch.category] || 0;
      if (count >= cap) continue;
      perCatArabic[ch.category] = count + 1;
      picked.push(ch);
    }
    const perCatIntl: Record<string, number> = {};
    for (const ch of intlList) {
      if (ch.category === 'Other') continue;
      const count = perCatIntl[ch.category] || 0;
      if (count >= 8) continue;
      perCatIntl[ch.category] = count + 1;
      picked.push(ch);
    }
    return picked.slice(0, 140);
  }

  // Category playlists (sports, news, movies, series, entertainment, kids): keep ALL top Arabic channels + top 8 international channels, Arabic FIRST
  const categoryArabic = ranked
    .filter((ch) => isArabicPreviewChannel(ch, sourceId))
    .slice(0, 20);
  const categoryIntl = ranked
    .filter((ch) => !isArabicPreviewChannel(ch, sourceId) && ch.category !== 'Other')
    .slice(0, 8);
  return [...categoryArabic, ...categoryIntl];
}

async function fetchPublicHttpWithRedirectGuard(
  rawUrl: string,
  headers: Record<string, string>,
  timeoutMs: number,
  method: 'GET' | 'HEAD' = 'GET'
) {
  let currentUrl = await assertSafePublicHttpUrl(rawUrl, 'stream URL');
  for (let hop = 0; hop < 4; hop++) {
    const resp = await fetch(currentUrl.toString(), {
      method,
      headers,
      redirect: 'manual',
      signal: AbortSignal.timeout(timeoutMs),
    });
    if (resp.status >= 300 && resp.status < 400) {
      const location = resp.headers.get('location');
      if (!location) throw new Error(`Redirect response (${resp.status}) missing Location.`);
      const nextRaw = new URL(location, currentUrl).toString();
      currentUrl = await assertSafePublicHttpUrl(nextRaw, 'redirect URL');
      continue;
    }
    return { response: resp, finalUrl: currentUrl };
  }
  throw new Error('Too many redirects from upstream stream host.');
}

function rewriteM3u8ManifestForProxy(
  manifestText: string,
  baseUrl: URL,
  proxyPath: '/api/iptv/stream' | '/api/media/stream',
  uaParam?: string,
  headerToken?: string,
): string {
  const wrapProxy = (target: string): string => {
    try {
      const resolved = new URL(target, baseUrl).toString();
      if (!/^https?:\/\//i.test(resolved)) return target;
      const uaSuffix = uaParam ? `&ua=${encodeURIComponent(uaParam)}` : '';
      const htSuffix = headerToken ? `&ht=${encodeURIComponent(headerToken)}` : '';
      return `${proxyPath}?url=${encodeURIComponent(resolved)}${uaSuffix}${htSuffix}`;
    } catch {
      return target;
    }
  };

  return manifestText
    .split(/\r?\n/)
    .map((rawLine) => {
      const trimmed = rawLine.trim();
      if (!trimmed) return rawLine;
      if (trimmed.startsWith('#')) {
        return rawLine.replace(/URI="([^"]+)"/g, (_m, uri) => `URI="${wrapProxy(uri)}"`);
      }
      return wrapProxy(trimmed);
    })
    .join('\n');
}

function getTmdbCredential(): string {
  return (process.env.TMDB_API_KEY || '').trim();
}

function getOpenSubtitlesCredential(): string {
  return (process.env.OPENSUBTITLES_API_KEY || '').trim();
}

function parsePositiveInt(raw: unknown): number | null {
  if (typeof raw !== 'string') return null;
  if (!/^\d{1,9}$/.test(raw)) return null;
  const num = Number.parseInt(raw, 10);
  return Number.isSafeInteger(num) && num > 0 ? num : null;
}

function parseNonNegativeInt(raw: unknown): number | null {
  if (typeof raw !== 'string') return null;
  if (!/^\d{1,4}$/.test(raw)) return null;
  const num = Number.parseInt(raw, 10);
  return Number.isSafeInteger(num) && num >= 0 ? num : null;
}

function resolveTmdbLang(raw: unknown): string {
  if (typeof raw === 'string' && /^[a-z]{2}(-[A-Z]{2})?$/.test(raw.trim())) {
    return raw.trim();
  }
  return 'ar-SA';
}

async function fetchTmdb(endpointPath: string, queryParams: Record<string, string> = {}) {
  const credential = getTmdbCredential();
  if (!credential) {
    return { ok: false as const, status: 503, configured: false, error: 'TMDB_API_KEY is not configured.' };
  }

  const url = new URL(`${TMDB_BASE_URL}${endpointPath}`);
  url.searchParams.set('language', queryParams.language || 'ar-SA');
  for (const [k, v] of Object.entries(queryParams)) {
    url.searchParams.set(k, v);
  }

  const headers: Record<string, string> = { Accept: 'application/json' };
  if (credential.includes('.')) {
    headers.Authorization = `Bearer ${credential}`;
  } else {
    url.searchParams.set('api_key', credential);
  }

  try {
    const response = await fetch(url.toString(), { headers });
    if (!response.ok) {
      return {
        ok: false as const,
        status: response.status,
        configured: true,
        error: `TMDB request failed (HTTP ${response.status}).`,
      };
    }
    const data = await response.json();
    return { ok: true as const, status: 200, data };
  } catch {
    return {
      ok: false as const,
      status: 502,
      configured: true,
      error: 'Unable to reach TMDB upstream service.',
    };
  }
}

interface RawTmdbItem {
  id: number;
  media_type?: string;
  title?: string;
  name?: string;
  overview?: string;
  poster_path?: string | null;
  backdrop_path?: string | null;
  release_date?: string;
  first_air_date?: string;
  vote_average?: number;
  genre_ids?: number[];
}

function mapMediaSummary(raw: RawTmdbItem, fallbackType?: 'movie' | 'tv') {
  const mediaType =
    raw.media_type === 'movie' || raw.media_type === 'tv' ? raw.media_type : fallbackType;
  if (!mediaType) return null;
  const title = mediaType === 'movie' ? raw.title || raw.name : raw.name || raw.title;
  if (!title) return null;
  const releaseDate =
    mediaType === 'movie'
      ? raw.release_date || raw.first_air_date || ''
      : raw.first_air_date || raw.release_date || '';

  return {
    id: raw.id,
    mediaType,
    mediaKey: `${mediaType}:${raw.id}`,
    title,
    overview: raw.overview || '',
    posterUrl: raw.poster_path ? `${TMDB_IMAGE_BASE}/w500${raw.poster_path}` : null,
    backdropUrl: raw.backdrop_path ? `${TMDB_IMAGE_BASE}/w1280${raw.backdrop_path}` : null,
    releaseDate,
    releaseYear: releaseDate.length >= 4 ? releaseDate.slice(0, 4) : '',
    voteAverage: typeof raw.vote_average === 'number' ? raw.vote_average : 0,
    genreIds: Array.isArray(raw.genre_ids) ? raw.genre_ids : [],
  };
}

async function startServer() {
  const app = express();
  app.use(express.json());

  app.get('/api/iptv/presets', (_req: Request, res: Response) => {
    res.json({
      repositoryUrl: 'https://github.com/iptv-org/iptv',
      disclaimer:
        'IPTV-org is an optional public catalog of publicly listed streams. Stream availability and regional rights vary by broadcaster.',
      starterSourceIds: [
        'iptv_org_arabic',
        'iptv_org_sports',
        'iptv_org_news',
        'iptv_org_movies',
        'iptv_org_series',
        'iptv_org_entertainment',
        'iptv_org_kids',
      ],
      presets: IPTV_ORG_PRESETS,
    });
  });

  const createMediaProxyHandler =
    (proxyPath: '/api/iptv/stream' | '/api/media/stream') =>
    async (req: Request, res: Response) => {
      const rawUrl = typeof req.query.url === 'string' ? req.query.url.trim() : '';
      if (!rawUrl) {
        return res.status(400).json({ error: 'Stream url query parameter is required.' });
      }
      const rawUa = typeof req.query.ua === 'string' ? req.query.ua.replace(/[\r\n]/g, '').trim().slice(0, 240) : '';
      const rawHt = typeof req.query.ht === 'string' ? req.query.ht.trim() : '';
      const headerProfile = streamHeaderTokenStore.resolve(rawHt);

      const upstreamHeaders: Record<string, string> = {
        'User-Agent':
          headerProfile?.userAgent ||
          rawUa ||
          'Mozilla/5.0 (Windows NT 10.0; Win64; x64) NovaTV-Preview/0.5.0',
        Accept: '*/*',
      };
      if (headerProfile?.referer) {
        upstreamHeaders.Referer = headerProfile.referer;
      }
      if (headerProfile?.origin) {
        upstreamHeaders.Origin = headerProfile.origin;
      }
      const rangeHeader = typeof req.headers.range === 'string' ? req.headers.range.trim() : '';
      if (rangeHeader && /^bytes=\d*-\d*(,\s*\d*-\d*)*$/i.test(rangeHeader)) {
        upstreamHeaders.Range = rangeHeader;
      }

      try {
        const { response, finalUrl } = await fetchPublicHttpWithRedirectGuard(
          rawUrl,
          upstreamHeaders,
          15_000,
        );

        if (!response.ok && response.status !== 206) {
          return res.status(response.status).json({ error: `Upstream stream returned HTTP ${response.status}.` });
        }

        const contentType = (response.headers.get('content-type') || '').toLowerCase();
        const lowerPath = finalUrl.pathname.toLowerCase();
        const isPlaylist =
          lowerPath.endsWith('.m3u8') ||
          lowerPath.endsWith('.m3u') ||
          lowerPath.includes('.m3u8') ||
          contentType.includes('mpegurl') ||
          contentType.includes('application/x-mpegurl');

        res.setHeader('Access-Control-Allow-Origin', '*');
        res.setHeader('Access-Control-Expose-Headers', 'Content-Range, Content-Length, Accept-Ranges');
        res.setHeader('Cache-Control', 'no-store');

        if (isPlaylist) {
          const text = await response.text();
          if (text.length > 4 * 1024 * 1024) {
            return res.status(413).json({ error: 'HLS manifest exceeded 4 MB limit.' });
          }
          const rewritten = rewriteM3u8ManifestForProxy(
            text,
            finalUrl,
            proxyPath,
            rawUa || undefined,
            headerProfile ? rawHt : undefined,
          );
          res.setHeader('Content-Type', 'application/vnd.apple.mpegurl; charset=utf-8');
          return res.send(rewritten);
        }

        res.status(response.status === 206 ? 206 : 200);
        if (lowerPath.endsWith('.vtt')) {
          res.setHeader('Content-Type', 'text/vtt; charset=utf-8');
        } else if (lowerPath.endsWith('.srt')) {
          res.setHeader('Content-Type', 'text/plain; charset=utf-8');
        } else {
          res.setHeader('Content-Type', contentType || 'video/mp4');
        }
        const acceptRanges = response.headers.get('accept-ranges');
        if (acceptRanges) res.setHeader('Accept-Ranges', acceptRanges);
        const contentRange = response.headers.get('content-range');
        if (contentRange) res.setHeader('Content-Range', contentRange);
        const contentLength = response.headers.get('content-length');
        if (contentLength) res.setHeader('Content-Length', contentLength);

        const reader = response.body?.getReader();
        if (!reader) {
          return res.status(502).end();
        }
        req.on('close', () => {
          reader.cancel().catch(() => undefined);
        });
        while (true) {
          const { done, value } = await reader.read();
          if (done) break;
          if (value) res.write(Buffer.from(value));
        }
        return res.end();
      } catch (err: any) {
        if (!res.headersSent) {
          const msg = err?.message || 'Unable to proxy stream.';
          const isValidation = /Invalid|permitted|blocked|restricted/i.test(msg);
          return res.status(isValidation ? 400 : 502).json({ error: msg });
        }
        return res.end();
      }
    };

  app.get('/api/iptv/stream', createMediaProxyHandler('/api/iptv/stream'));
  app.get('/api/media/stream', createMediaProxyHandler('/api/media/stream'));

  app.post('/api/iptv/fetch', async (req: Request, res: Response) => {
    const rawUrl = typeof req.body?.url === 'string' ? req.body.url.trim() : '';
    const sourceId =
      typeof req.body?.sourceId === 'string' && req.body.sourceId.trim()
        ? req.body.sourceId.trim().slice(0, 80)
        : `custom_${Date.now()}`;
    const sourceName =
      typeof req.body?.name === 'string' && req.body.name.trim()
        ? req.body.name.trim().slice(0, 100)
        : 'Custom Playlist';
    const categoryHint =
      typeof req.body?.categoryHint === 'string'
        ? (req.body.categoryHint as IptvCategory)
        : null;
    const curated = req.body?.curated !== false;
    const languageHint = sourceId === 'iptv_org_arabic' ? 'Arabic' : null;

    let validatedUrl: URL;
    try {
      validatedUrl = await assertSafePublicHttpUrl(rawUrl, 'playlist URL');
    } catch (err: any) {
      return res.status(400).json({ error: err?.message || 'Invalid playlist URL.' });
    }

    try {
      const response = await fetch(validatedUrl.toString(), {
        headers: {
          Accept: 'audio/x-mpegurl, application/vnd.apple.mpegurl, text/plain, */*',
          'User-Agent': 'NovaTV-Preview/0.5.0',
        },
        signal: AbortSignal.timeout(15_000),
      });

      if (!response.ok) {
        return res.status(502).json({
          error: `Playlist server returned HTTP ${response.status}.`,
        });
      }

      const contentLengthHeader = response.headers.get('content-length');
      if (contentLengthHeader && Number.parseInt(contentLengthHeader, 10) > MAX_M3U_BYTES) {
        return res.status(413).json({
          error: 'Playlist exceeds 15 MB preview size cap.',
        });
      }

      const reader = response.body?.getReader();
      if (!reader) {
        return res.status(502).json({ error: 'Upstream returned an empty response.' });
      }

      const chunks: Uint8Array[] = [];
      let totalBytes = 0;
      while (true) {
        const { done, value } = await reader.read();
        if (done) break;
        if (value) {
          totalBytes += value.byteLength;
          if (totalBytes > MAX_M3U_BYTES) {
            await reader.cancel();
            return res.status(413).json({
              error: 'Playlist stream exceeded 15 MB preview size limit.',
            });
          }
          chunks.push(value);
        }
      }

      const decoder = new TextDecoder('utf-8');
      const fullText =
        chunks.map((c) => decoder.decode(c, { stream: true })).join('') + decoder.decode();
      const parsed = parseM3uPlaylist(fullText, sourceId, sourceName, categoryHint, languageHint);
      const finalChannels = curated ? curateIptvChannels(parsed.channels, sourceId) : parsed.channels;

      return res.json({
        sourceId,
        sourceName,
        url: validatedUrl.toString(),
        epgUrl: parsed.epgUrl,
        totalEntriesSeen: parsed.totalEntriesSeen,
        duplicatesRemoved: parsed.duplicatesRemoved,
        curatedCount: finalChannels.length,
        rawChannelCount: parsed.channels.length,
        channels: finalChannels,
      });
    } catch (err: any) {
      return res.status(502).json({
        error:
          err?.name === 'TimeoutError'
            ? 'Timed out waiting for playlist host.'
            : 'Unable to fetch remote M3U playlist.',
      });
    }
  });

  app.post('/api/addons/inspect', async (req: Request, res: Response) => {
    const rawUrl = typeof req.body?.url === 'string' ? req.body.url.trim() : '';
    let baseInput = rawUrl.split('#')[0].split('?')[0];
    if (baseInput.toLowerCase().endsWith('/manifest.json')) {
      baseInput = baseInput.slice(0, -'/manifest.json'.length);
    }
    baseInput = baseInput.replace(/\/+$/, '');

    let validatedBase: URL;
    try {
      validatedBase = await assertSafePublicHttpUrl(baseInput, 'addon URL');
    } catch (err: any) {
      return res.status(400).json({ error: err?.message || 'Invalid Stremio addon URL.' });
    }

    const baseUrl = validatedBase.toString().replace(/\/+$/, '');
    try {
      const response = await fetch(`${baseUrl}/manifest.json`, {
        headers: { Accept: 'application/json', 'User-Agent': 'NovaTV-Preview/0.5.0' },
        signal: AbortSignal.timeout(10_000),
      });
      if (!response.ok) {
        return res.status(502).json({ error: `Addon returned HTTP ${response.status}.` });
      }
      const rawText = await response.text();
      if (rawText.length > 2 * 1024 * 1024) {
        return res.status(413).json({ error: 'Addon manifest exceeds 2 MB cap.' });
      }
      let manifest: any;
      try {
        manifest = JSON.parse(rawText);
      } catch {
        return res.status(502).json({ error: 'Malformed JSON from addon manifest endpoint.' });
      }

      if (
        !manifest ||
        typeof manifest !== 'object' ||
        typeof manifest.id !== 'string' ||
        !manifest.id.trim() ||
        typeof manifest.name !== 'string' ||
        !manifest.name.trim() ||
        typeof manifest.version !== 'string' ||
        !manifest.version.trim() ||
        !Array.isArray(manifest.resources) ||
        manifest.resources.length === 0
      ) {
        return res.status(422).json({
          error: 'Invalid Stremio manifest: missing id, name, version, or resources.',
        });
      }

      const resources = manifest.resources
        .map((r: any) =>
          typeof r === 'string'
            ? { name: r, types: [], idPrefixes: [] }
            : r && typeof r.name === 'string'
              ? {
                  name: r.name,
                  types: Array.isArray(r.types) ? r.types : [],
                  idPrefixes: Array.isArray(r.idPrefixes) ? r.idPrefixes : [],
                }
              : null
        )
        .filter(Boolean);

      const catalogs = Array.isArray(manifest.catalogs)
        ? manifest.catalogs
            .filter((c: any) => c && typeof c.type === 'string' && typeof c.id === 'string')
            .map((c: any) => ({
              type: c.type,
              id: c.id,
              name: typeof c.name === 'string' && c.name.trim() ? c.name : c.id,
            }))
        : [];

      return res.json({
        baseUrl,
        manifest: {
          id: manifest.id.trim(),
          name: manifest.name.trim(),
          version: manifest.version.trim(),
          description: typeof manifest.description === 'string' ? manifest.description : '',
          types: Array.isArray(manifest.types) ? manifest.types : [],
          idPrefixes: Array.isArray(manifest.idPrefixes) ? manifest.idPrefixes : [],
          resources,
          catalogs,
        },
      });
    } catch (err: any) {
      return res.status(502).json({
        error:
          err?.name === 'TimeoutError'
            ? 'Timed out waiting for addon manifest.'
            : 'Unable to reach Stremio addon host.',
      });
    }
  });

  app.post('/api/addons/catalog', async (req: Request, res: Response) => {
    const rawBase = typeof req.body?.addonUrl === 'string' ? req.body.addonUrl.trim() : '';
    const mediaType = typeof req.body?.type === 'string' && req.body.type.trim() ? req.body.type.trim() : 'movie';
    const catalogId = typeof req.body?.catalogId === 'string' ? req.body.catalogId.trim() : '';
    if (!catalogId || catalogId.length > 80) {
      return res.status(400).json({ error: 'Invalid catalogId.' });
    }

    let validatedBase: URL;
    try {
      validatedBase = await assertSafePublicHttpUrl(rawBase.replace(/\/+$/, ''), 'addon URL');
    } catch (err: any) {
      return res.status(400).json({ error: err?.message || 'Invalid addon URL.' });
    }

    const baseUrl = validatedBase.toString().replace(/\/+$/, '');
    try {
      const target = `${baseUrl}/catalog/${encodeURIComponent(mediaType)}/${encodeURIComponent(catalogId)}.json`;
      const response = await fetch(target, {
        headers: { Accept: 'application/json', 'User-Agent': 'NovaTV-Preview/0.5.0' },
        signal: AbortSignal.timeout(10_000),
      });
      if (!response.ok) {
        return res.status(502).json({ error: `Addon catalog returned HTTP ${response.status}.` });
      }
      const data = (await response.json()) as { metas?: any[] };
      const items = Array.isArray(data?.metas)
        ? data.metas
            .filter((m) => m && typeof m.id === 'string' && typeof m.name === 'string')
            .slice(0, 40)
            .map((m) => ({
              id: m.id,
              type: (m.type || mediaType).toString(),
              name: m.name.toString(),
              posterUrl: typeof m.poster === 'string' && /^https?:\/\//i.test(m.poster) ? m.poster : null,
              backdropUrl: typeof m.background === 'string' && /^https?:\/\//i.test(m.background) ? m.background : null,
              description: typeof m.description === 'string' ? m.description : '',
              releaseInfo: typeof m.releaseInfo === 'string' ? m.releaseInfo : '',
              rating: typeof m.imdbRating === 'string' ? m.imdbRating : '',
            }))
        : [];
      return res.json({ items });
    } catch {
      return res.status(502).json({ error: 'Unable to fetch catalog from addon.' });
    }
  });

  const BROWSER_UA =
    'Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36';

  async function probePlayableRangeHead(
    streamUrl: string,
    extraHeaders: Record<string, string> = {},
  ): Promise<{ ok: boolean; contentType: string }> {
    const isHls = streamUrl.toLowerCase().includes('.m3u8');
    try {
      const { response } = await fetchPublicHttpWithRedirectGuard(
        streamUrl,
        {
          'User-Agent': BROWSER_UA,
          ...extraHeaders,
          Range: 'bytes=0-63',
        },
        3_500,
        'GET',
      );
      if (!response.ok) return { ok: false, contentType: '' };
      const contentType = (response.headers.get('content-type') || '').toLowerCase();
      if (contentType.includes('text/html') || contentType.includes('application/json')) {
        return { ok: false, contentType };
      }
      const reader = response.body?.getReader();
      let headText = '';
      if (reader) {
        const { value } = await reader.read();
        try {
          await reader.cancel();
        } catch {
          // ignore
        }
        if (value && value.length > 0) {
          headText = Buffer.from(value.slice(0, 64)).toString('latin1');
        }
      } else {
        headText = (await response.text()).slice(0, 64);
      }
      return { ok: isValidStreamProbeHead(headText, isHls), contentType };
    } catch {
      return { ok: false, contentType: '' };
    }
  }

  async function fetchStremioAddonCandidates(
    addonUrl: string,
    addonName: string,
    type: 'movie' | 'series',
    candidateIds: string[],
  ): Promise<RawStreamCandidate[]> {
    const validatedBase = await assertSafePublicHttpUrl(addonUrl.replace(/\/+$/, ''), 'addon URL');
    const baseUrl = validatedBase.toString().replace(/\/+$/, '');

    for (const candidateId of candidateIds) {
      const target = `${baseUrl}/stream/${type}/${encodeURIComponent(candidateId)}.json`;
      const { response } = await fetchPublicHttpWithRedirectGuard(
        target,
        { Accept: 'application/json', 'User-Agent': BROWSER_UA },
        7_000,
        'GET',
      );
      if (!response.ok) continue;
      const data = (await response.json()) as { streams?: any[] };
      const rawList = Array.isArray(data?.streams) ? data.streams : [];
      const extracted: RawStreamCandidate[] = [];

      for (const s of rawList.slice(0, 14)) {
        const rawStreamUrl = typeof s?.url === 'string' ? s.url.trim() : '';
        if (!/^https?:\/\//i.test(rawStreamUrl)) continue;
        const reqHeaders = s?.behaviorHints?.proxyHeaders?.request || {};
        const headerMap: Record<string, string> = {};
        if (typeof reqHeaders === 'object' && reqHeaders !== null) {
          for (const [k, v] of Object.entries(reqHeaders)) {
            if (typeof v === 'string' && v.trim()) headerMap[k] = v.trim();
          }
        }
        const subtitles = Array.isArray(s?.subtitles)
          ? s.subtitles
              .filter((sub: any) => typeof sub?.url === 'string' && /^https?:\/\//i.test(sub.url))
              .slice(0, 8)
              .map((sub: any) => ({
                url: sub.url.trim(),
                label: (sub.lang || 'ترجمة').toString(),
                languageCode: (sub.lang || 'und').toString().toLowerCase(),
              }))
          : [];

        const desc = [s.name, s.title, s.description, s?.behaviorHints?.filename]
          .filter(Boolean)
          .join(' ');
        const explicitRes = parseExplicitStreamResolution(desc);

        // If stream points to a supported hoster embed page, resolve direct video/HLS via OpenStream extractors
        const hosterFamily = detectSupportedHoster(rawStreamUrl);
        if (hosterFamily) {
          try {
            const { response: hostResp, finalUrl } = await fetchPublicHttpWithRedirectGuard(
              rawStreamUrl,
              { 'User-Agent': BROWSER_UA, ...headerMap },
              5_500,
              'GET',
            );
            if (hostResp.ok) {
              const html = await hostResp.text();
              const hostStreams = extractHosterStreamsFromHtml(
                hosterFamily,
                finalUrl.toString(),
                html,
              );
              for (const hs of hostStreams) {
                const mergedHeaders = { ...headerMap, ...hs.headers };
                const token = streamHeaderTokenStore.store({
                  referer: mergedHeaders.Referer,
                  origin: mergedHeaders.Origin,
                  userAgent: mergedHeaders['User-Agent'],
                });
                extracted.push({
                  providerId: addonName.toLowerCase().replace(/\W+/g, '_'),
                  providerName: `${addonName} · ${hs.host}`,
                  providerKind: 'stremio',
                  url: hs.url,
                  title: (s.name || s.title || hs.host).toString(),
                  description: (s.description || s.title || '').toString(),
                  resolution: explicitRes,
                  isAdaptive: hs.isHls,
                  headers: mergedHeaders,
                  headerToken: token,
                  subtitles,
                });
              }
              continue;
            }
          } catch {
            // Ignore failed hoster page and continue checking remaining links
          }
        }

        const directToken = streamHeaderTokenStore.store({
          referer: headerMap.Referer,
          origin: headerMap.Origin,
          userAgent: headerMap['User-Agent'],
        });
        extracted.push({
          providerId: addonName.toLowerCase().replace(/\W+/g, '_'),
          providerName: addonName,
          providerKind: 'stremio',
          url: rawStreamUrl,
          title: (s.name || s.title || 'Stream').toString(),
          description: (s.description || s.title || s?.behaviorHints?.filename || '').toString(),
          resolution: explicitRes,
          headers: Object.keys(headerMap).length > 0 ? headerMap : undefined,
          headerToken: directToken,
          subtitles,
        });
      }

      if (extracted.length > 0) {
        // OpenStream 16-byte Range Probe: keep only verified video/HLS streams (drops HTML download/captcha pages)
        const probed = await Promise.all(
          extracted.slice(0, 10).map(async (item) => {
            const probe = await probePlayableRangeHead(item.url, item.headers || {});
            return probe.ok ? { ...item, isVerifiedPlayable: true } : null;
          }),
        );
        const verified = probed.filter((x): x is NonNullable<typeof x> => x !== null);
        if (verified.length > 0) {
          return verified;
        }
      }
    }
    return [];
  }

  app.post('/api/addons/streams', async (req: Request, res: Response) => {
    const rawBase = typeof req.body?.addonUrl === 'string' ? req.body.addonUrl.trim() : '';
    const mediaType = req.body?.type === 'series' ? 'series' : 'movie';
    const candidateIds: string[] = Array.isArray(req.body?.candidateIds)
      ? req.body.candidateIds
          .filter((id: unknown): id is string => typeof id === 'string' && id.trim().length > 0 && id.trim().length <= 80)
          .map((id: string) => id.trim())
          .slice(0, 4)
      : typeof req.body?.id === 'string' && req.body.id.trim() && req.body.id.trim().length <= 80
        ? [req.body.id.trim()]
        : [];

    if (candidateIds.length === 0) {
      return res.status(400).json({ error: 'Invalid media ID.' });
    }

    try {
      const items = await fetchStremioAddonCandidates(rawBase, 'Stremio', mediaType, candidateIds);
      const streams = items.map((item) => ({
        title: item.title || 'Stream',
        subtitle: item.description || item.url,
        streamUrl: item.url,
        resolution: item.resolution,
        subtitles: item.subtitles || [],
        userAgent: item.headers?.['User-Agent'],
      }));
      return res.json({ streams });
    } catch (err: any) {
      const msg = err?.message || 'Unable to fetch streams from addon.';
      return res.status(msg.includes('Invalid') || msg.includes('blocked') ? 400 : 502).json({ error: msg });
    }
  });

  app.post('/api/streams/resolve', async (req: Request, res: Response) => {
    const mediaType = req.body?.mediaType === 'tv' ? 'tv' : 'movie';
    const tmdbId = parsePositiveInt(String(req.body?.tmdbId ?? ''));
    const imdbId =
      typeof req.body?.imdbId === 'string' && /^tt\d{4,12}$/i.test(req.body.imdbId.trim())
        ? req.body.imdbId.trim()
        : null;
    const title = typeof req.body?.title === 'string' ? req.body.title.trim().slice(0, 140) : '';
    const seasonNumber =
      mediaType === 'tv' ? parsePositiveInt(String(req.body?.seasonNumber ?? '')) : null;
    const episodeNumber =
      mediaType === 'tv' ? parsePositiveInt(String(req.body?.episodeNumber ?? '')) : null;

    if (!tmdbId) {
      return res.status(400).json({ error: 'Valid positive tmdbId is required.' });
    }
    if (mediaType === 'tv' && (!seasonNumber || !episodeNumber)) {
      return res.status(400).json({ error: 'Season and episode numbers are required for series.' });
    }

    const canonicalIds = buildCanonicalIds({
      mediaType,
      tmdbId,
      imdbId,
      title,
      seasonNumber: seasonNumber ?? undefined,
      episodeNumber: episodeNumber ?? undefined,
    });
    if (canonicalIds.length === 0) {
      return res.status(400).json({ error: 'Unable to derive canonical media identifier.' });
    }

    const userAddons: Array<{ addonUrl: string; name: string }> = Array.isArray(req.body?.addons)
      ? req.body.addons
          .filter(
            (a: any) =>
              a &&
              typeof a.addonUrl === 'string' &&
              /^https?:\/\//i.test(a.addonUrl.trim()) &&
              typeof a.name === 'string',
          )
          .slice(0, 8)
      : [];

    const includeOpenStreamPresets = req.body?.includeOpenStreamPresets !== false;
    const includeWebRoutes = req.body?.includeWebRoutes !== false;
    const blockedProviders = new Set<string>(
      Array.isArray(req.body?.blockedProviders)
        ? req.body.blockedProviders.filter((id: unknown): id is string => typeof id === 'string')
        : [],
    );
    const stremioType = mediaType === 'tv' ? 'series' : 'movie';

    const addonPool = userAddons.filter((ad) => !blockedProviders.has(ad.name));
    if (includeOpenStreamPresets) {
      for (const preset of OPENSTREAM_STREMIO_PRESETS) {
        const base = preset.manifestUrl.replace(/\/manifest\.json$/i, '');
        if (
          !blockedProviders.has(preset.name) &&
          !addonPool.some((a) => a.addonUrl.replace(/\/+$/, '') === base)
        ) {
          addonPool.push({ addonUrl: base, name: preset.name });
        }
      }
    }

    const [addonSettled, extractedRoutes, extraSubtitles] = await Promise.all([
      Promise.allSettled(
        addonPool.map((ad) =>
          fetchStremioAddonCandidates(ad.addonUrl, ad.name, stremioType, canonicalIds),
        ),
      ),
      includeWebRoutes
        ? extractDirectStreamsFromRoutes(
            {
              mediaType,
              tmdbId,
              imdbId,
              title,
              seasonNumber: seasonNumber ?? undefined,
              episodeNumber: episodeNumber ?? undefined,
            },
            blockedProviders,
          ).catch(() => [])
        : Promise.resolve([]),
      fetchOpenStreamSubtitles({
        mediaType,
        tmdbId,
        imdbId,
        title,
        seasonNumber: seasonNumber ?? undefined,
        episodeNumber: episodeNumber ?? undefined,
      }).catch(() => []),
    ]);

    const directCandidates: RawStreamCandidate[] = [];
    const providerErrors: Array<{ providerId: string; error: string }> = [];
    addonSettled.forEach((entry, idx) => {
      const ad = addonPool[idx];
      if (entry.status === 'fulfilled') {
        directCandidates.push(...entry.value);
      } else {
        providerErrors.push({
          providerId: ad.name,
          error: entry.reason instanceof Error ? entry.reason.message : 'فشل مزود البث',
        });
      }
    });

    const mergeSubtitles = (c: RawStreamCandidate): RawStreamCandidate => {
      const merged = [...(c.subtitles || []), ...extraSubtitles];
      const byUrl = new Map<string, (typeof merged)[number]>();
      for (const s of merged) {
        if (s?.url && !byUrl.has(s.url)) byUrl.set(s.url, s);
      }
      return {
        ...c,
        subtitles: Array.from(byUrl.values()),
      };
    };

    const allDirectCandidates = [...extractedRoutes, ...directCandidates].map(mergeSubtitles);

    return res.json({
      canonicalIds,
      candidates: allDirectCandidates,
      providerErrors,
    });
  });

  app.post('/api/xtream/auth', async (req: Request, res: Response) => {
    const rawServer = typeof req.body?.serverUrl === 'string' ? req.body.serverUrl.trim() : '';
    const username = typeof req.body?.username === 'string' ? req.body.username.trim() : '';
    const password = typeof req.body?.password === 'string' ? req.body.password : '';

    if (!username || !password) {
      return res.status(400).json({ error: 'Username and password are required.' });
    }

    const cleanedServer = rawServer.replace(/\/player_api\.php$/i, '').replace(/\/+$/, '');
    let validatedBase: URL;
    try {
      validatedBase = await assertSafePublicHttpUrl(cleanedServer, 'Xtream server URL');
    } catch (err: any) {
      return res.status(400).json({ error: err?.message || 'Invalid Xtream server URL.' });
    }

    const baseUrl = validatedBase.toString().replace(/\/+$/, '');
    try {
      const apiUrl = new URL(`${baseUrl}/player_api.php`);
      apiUrl.searchParams.set('username', username);
      apiUrl.searchParams.set('password', password);
      const response = await fetch(apiUrl.toString(), {
        headers: { Accept: 'application/json', 'User-Agent': 'NovaTV-Preview/0.5.0' },
        signal: AbortSignal.timeout(10_000),
      });
      if (!response.ok) {
        return res.status(502).json({ error: `Xtream server returned HTTP ${response.status}.` });
      }
      const payload = (await response.json()) as { user_info?: Record<string, any> };
      const ui = payload?.user_info;
      if (!ui) {
        return res.status(502).json({ error: 'Malformed Xtream response: missing user_info.' });
      }
      const authOk = ui.auth === 1 || ui.auth === '1';
      const status = typeof ui.status === 'string' ? ui.status : 'Unknown';
      if (!authOk) {
        return res.status(401).json({
          error: ui.message || `Xtream authentication rejected (status: ${status}).`,
        });
      }
      return res.json({
        serverUrl: baseUrl,
        accountInfo: {
          username: ui.username || username,
          status,
          expDate: ui.exp_date || null,
          activeCons: Number.parseInt(String(ui.active_cons ?? '0'), 10) || 0,
          maxCons: Number.parseInt(String(ui.max_connections ?? '1'), 10) || 1,
        },
      });
    } catch (err: any) {
      return res.status(502).json({
        error:
          err?.name === 'TimeoutError'
            ? 'Timed out waiting for Xtream server.'
            : 'Unable to reach Xtream server.',
      });
    }
  });

  app.post('/api/xtream/catalog', async (req: Request, res: Response) => {
    const rawServer = typeof req.body?.serverUrl === 'string' ? req.body.serverUrl.trim() : '';
    const username = typeof req.body?.username === 'string' ? req.body.username.trim() : '';
    const password = typeof req.body?.password === 'string' ? req.body.password : '';
    const catalogType = req.body?.type === 'series' ? 'series' : 'vod';
    const seriesId = typeof req.body?.seriesId === 'number' || typeof req.body?.seriesId === 'string'
      ? String(req.body.seriesId).trim()
      : '';

    if (!username || !password) {
      return res.status(400).json({ error: 'Xtream username and password are required.' });
    }

    const cleanedServer = rawServer.replace(/\/player_api\.php$/i, '').replace(/\/+$/, '');
    let validatedBase: URL;
    try {
      validatedBase = await assertSafePublicHttpUrl(cleanedServer, 'Xtream server URL');
    } catch (err: any) {
      return res.status(400).json({ error: err?.message || 'Invalid Xtream server URL.' });
    }

    const baseUrl = validatedBase.toString().replace(/\/+$/, '');
    try {
      if (seriesId) {
        const infoUrl = new URL(`${baseUrl}/player_api.php`);
        infoUrl.searchParams.set('username', username);
        infoUrl.searchParams.set('password', password);
        infoUrl.searchParams.set('action', 'get_series_info');
        infoUrl.searchParams.set('series_id', seriesId);
        const resp = await fetch(infoUrl.toString(), {
          headers: { Accept: 'application/json', 'User-Agent': 'NovaTV-Preview/0.5.0' },
          signal: AbortSignal.timeout(12_000),
        });
        if (!resp.ok) {
          return res.status(502).json({ error: `Xtream server returned HTTP ${resp.status}.` });
        }
        const payload = (await resp.json()) as { episodes?: Record<string, any[]> };
        const episodes: any[] = [];
        for (const [seasonKey, arr] of Object.entries(payload?.episodes || {})) {
          if (!Array.isArray(arr)) continue;
          const seasonNumber = Number.parseInt(seasonKey, 10) || 1;
          for (const ep of arr) {
            if (!ep?.id) continue;
            const ext = (ep.container_extension || 'mp4').toString().trim() || 'mp4';
            episodes.push({
              id: String(ep.id),
              seasonNumber,
              episodeNumber: Number.parseInt(String(ep.episode_num || '1'), 10) || 1,
              title: (ep.title || `Episode ${ep.episode_num || 1}`).toString(),
              durationLabel: ep?.info?.duration ? String(ep.info.duration) : '',
              streamUrl: `${baseUrl}/series/${encodeURIComponent(username)}/${encodeURIComponent(password)}/${encodeURIComponent(String(ep.id))}.${encodeURIComponent(ext)}`,
            });
          }
        }
        episodes.sort((a, b) => a.seasonNumber - b.seasonNumber || a.episodeNumber - b.episodeNumber);
        return res.json({ episodes });
      }

      const apiUrl = new URL(`${baseUrl}/player_api.php`);
      apiUrl.searchParams.set('username', username);
      apiUrl.searchParams.set('password', password);
      apiUrl.searchParams.set('action', catalogType === 'series' ? 'get_series' : 'get_vod_streams');
      const resp = await fetch(apiUrl.toString(), {
        headers: { Accept: 'application/json', 'User-Agent': 'NovaTV-Preview/0.5.0' },
        signal: AbortSignal.timeout(15_000),
      });
      if (!resp.ok) {
        return res.status(502).json({ error: `Xtream server returned HTTP ${resp.status}.` });
      }
      const list = (await resp.json()) as any[];
      if (!Array.isArray(list)) {
        return res.json({ items: [] });
      }

      if (catalogType === 'series') {
        const items = list
          .filter((s) => s?.series_id && s?.name)
          .slice(0, 60)
          .map((s) => ({
            seriesId: Number(s.series_id),
            name: String(s.name),
            posterUrl: typeof s.cover === 'string' && /^https?:\/\//i.test(s.cover) ? s.cover : null,
            releaseDate: s.releaseDate ? String(s.releaseDate) : '',
            rating: Number.parseFloat(String(s.rating || '0')) || 0,
          }));
        return res.json({ items });
      }

      const items = list
        .filter((v) => v?.stream_id && v?.name)
        .slice(0, 60)
        .map((v) => {
          const ext = (v.container_extension || 'mp4').toString().trim() || 'mp4';
          return {
            streamId: Number(v.stream_id),
            name: String(v.name),
            posterUrl: typeof v.stream_icon === 'string' && /^https?:\/\//i.test(v.stream_icon) ? v.stream_icon : null,
            containerExtension: ext,
            streamUrl: `${baseUrl}/movie/${encodeURIComponent(username)}/${encodeURIComponent(password)}/${encodeURIComponent(String(v.stream_id))}.${encodeURIComponent(ext)}`,
          };
        });
      return res.json({ items });
    } catch {
      return res.status(502).json({ error: 'Unable to query Xtream catalog.' });
    }
  });

  app.get('/api/tmdb/status', (_req: Request, res: Response) => {
    res.json({ configured: getTmdbCredential().length > 0 });
  });

  app.get('/api/tmdb/home', async (req: Request, res: Response) => {
    const lang = resolveTmdbLang(req.query.lang);
    const [trendingRes, seriesRes, genresRes] = await Promise.all([
      fetchTmdb('/trending/movie/week', { page: '1', language: lang }),
      fetchTmdb('/tv/popular', { page: '1', language: lang }),
      fetchTmdb('/genre/movie/list', { language: lang }),
    ]);

    if (!trendingRes.ok) {
      return res.status(trendingRes.status).json({
        configured: trendingRes.configured,
        error: trendingRes.error,
      });
    }

    const trendingMovies = ((trendingRes.data.results as RawTmdbItem[]) || [])
      .map((item) => mapMediaSummary(item, 'movie'))
      .filter(Boolean);

    const popularSeries = seriesRes.ok
      ? ((seriesRes.data.results as RawTmdbItem[]) || [])
          .map((item) => mapMediaSummary(item, 'tv'))
          .filter(Boolean)
      : [];

    const genres = genresRes.ok && Array.isArray(genresRes.data.genres)
      ? genresRes.data.genres.slice(0, 10)
      : [];

    return res.json({
      configured: true,
      featuredMovie: trendingMovies[0] || null,
      trendingMovies,
      popularSeries,
      recommendedCategories: genres,
    });
  });

  app.get('/api/tmdb/discover', async (req: Request, res: Response) => {
    const lang = resolveTmdbLang(req.query.lang);
    const mediaType = req.query.mediaType === 'tv' ? 'tv' : 'movie';
    const page = parsePositiveInt(req.query.page) ?? 1;
    const genreId = req.query.genreId ? parsePositiveInt(req.query.genreId) : null;

    if (req.query.genreId && genreId === null) {
      return res.status(400).json({ error: 'Invalid genreId parameter.' });
    }

    const endpoint = genreId
      ? mediaType === 'movie'
        ? '/discover/movie'
        : '/discover/tv'
      : mediaType === 'movie'
        ? '/movie/popular'
        : '/tv/popular';

    const params: Record<string, string> = { page: String(page), language: lang };
    if (genreId) {
      params.with_genres = String(genreId);
      params.sort_by = 'popularity.desc';
    }

    const [catalogRes, genresRes] = await Promise.all([
      fetchTmdb(endpoint, params),
      fetchTmdb(mediaType === 'movie' ? '/genre/movie/list' : '/genre/tv/list', { language: lang }),
    ]);

    if (!catalogRes.ok) {
      return res.status(catalogRes.status).json({
        configured: catalogRes.configured,
        error: catalogRes.error,
      });
    }

    const items = ((catalogRes.data.results as RawTmdbItem[]) || [])
      .map((item) => mapMediaSummary(item, mediaType))
      .filter(Boolean);

    const genres = genresRes.ok && Array.isArray(genresRes.data.genres)
      ? genresRes.data.genres.slice(0, 12)
      : [];

    return res.json({ configured: true, items, genres, page });
  });

  app.get('/api/tmdb/search', async (req: Request, res: Response) => {
    const lang = resolveTmdbLang(req.query.lang);
    const rawQuery = typeof req.query.query === 'string' ? req.query.query.trim() : '';
    if (!rawQuery) {
      return res.json({ configured: getTmdbCredential().length > 0, results: [] });
    }
    if (rawQuery.length > 120) {
      return res.status(400).json({ error: 'Search query exceeds maximum length.' });
    }

    const result = await fetchTmdb('/search/multi', {
      query: rawQuery,
      include_adult: 'false',
      page: '1',
      language: lang,
    });

    if (!result.ok) {
      return res.status(result.status).json({
        configured: result.configured,
        error: result.error,
      });
    }

    const items = ((result.data.results as RawTmdbItem[]) || [])
      .map((item) => mapMediaSummary(item))
      .filter(Boolean);

    return res.json({ configured: true, results: items });
  });

  app.get('/api/tmdb/details/:mediaType/:id', async (req: Request, res: Response) => {
    const lang = resolveTmdbLang(req.query.lang);
    const mediaType = req.params.mediaType === 'tv' ? 'tv' : req.params.mediaType === 'movie' ? 'movie' : null;
    const id = parsePositiveInt(req.params.id);

    if (!mediaType || id === null) {
      return res.status(400).json({ error: 'Invalid mediaType or id.' });
    }

    const result = await fetchTmdb(`/${mediaType}/${id}`, { append_to_response: 'credits,external_ids', language: lang });
    if (!result.ok) {
      return res.status(result.status).json({
        configured: result.configured,
        error: result.error,
      });
    }

    const d = result.data as Record<string, any>;
    let overview = typeof d.overview === 'string' ? d.overview : '';
    if (!overview && lang !== 'en-US') {
      const enFallback = await fetchTmdb(`/${mediaType}/${id}`, { language: 'en-US' });
      if (enFallback.ok && typeof (enFallback.data as any)?.overview === 'string') {
        overview = (enFallback.data as any).overview;
      }
    }

    const imdbId =
      typeof d.external_ids?.imdb_id === 'string' && d.external_ids.imdb_id.trim()
        ? d.external_ids.imdb_id.trim()
        : typeof d.imdb_id === 'string' && d.imdb_id.trim()
          ? d.imdb_id.trim()
          : null;
    const releaseDate = (mediaType === 'movie' ? d.release_date : d.first_air_date) || '';
    const runtimeLabel =
      mediaType === 'movie'
        ? typeof d.runtime === 'number' && d.runtime > 0
          ? `${Math.floor(d.runtime / 60)}س ${d.runtime % 60}د`
          : ''
        : typeof d.number_of_seasons === 'number' && d.number_of_seasons > 0
          ? `${d.number_of_seasons} مواسم`
          : '';

    const cast = Array.isArray(d.credits?.cast)
      ? d.credits.cast.slice(0, 14).map((c: any) => ({
          id: c.id,
          name: c.name,
          character: c.character || '',
          profileUrl: c.profile_path ? `${TMDB_IMAGE_BASE}/w185${c.profile_path}` : null,
        }))
      : [];

    const seasons =
      mediaType === 'tv' && Array.isArray(d.seasons)
        ? d.seasons
            .filter((s: any) => typeof s.season_number === 'number' && s.season_number >= 0)
            .map((s: any) => ({
              seasonNumber: s.season_number,
              name: s.name,
              episodeCount: s.episode_count || 0,
              airDate: s.air_date || '',
            }))
        : [];

    return res.json({
      configured: true,
      details: {
        id: d.id,
        imdbId,
        mediaType,
        mediaKey: `${mediaType}:${d.id}`,
        title: mediaType === 'movie' ? d.title : d.name,
        overview,
        posterUrl: d.poster_path ? `${TMDB_IMAGE_BASE}/w500${d.poster_path}` : null,
        backdropUrl: d.backdrop_path ? `${TMDB_IMAGE_BASE}/w1280${d.backdrop_path}` : null,
        releaseDate,
        releaseYear: releaseDate.length >= 4 ? releaseDate.slice(0, 4) : '',
        runtimeLabel,
        voteAverage: typeof d.vote_average === 'number' ? d.vote_average : 0,
        genres: Array.isArray(d.genres) ? d.genres : [],
        cast,
        seasons,
      },
    });
  });

  app.get('/api/tmdb/tv/:id/season/:seasonNumber', async (req: Request, res: Response) => {
    const lang = resolveTmdbLang(req.query.lang);
    const id = parsePositiveInt(req.params.id);
    const seasonNumber = parseNonNegativeInt(req.params.seasonNumber);

    if (id === null || seasonNumber === null) {
      return res.status(400).json({ error: 'Invalid series id or seasonNumber.' });
    }

    const result = await fetchTmdb(`/tv/${id}/season/${seasonNumber}`, { language: lang });
    if (!result.ok) {
      return res.status(result.status).json({
        configured: result.configured,
        error: result.error,
      });
    }

    const episodes = Array.isArray(result.data.episodes)
      ? result.data.episodes.map((ep: any) => ({
          id: ep.id,
          episodeNumber: ep.episode_number,
          seasonNumber: ep.season_number,
          name: ep.name,
          overview: ep.overview || '',
          airDate: ep.air_date || '',
          runtimeMinutes: ep.runtime || null,
          stillUrl: ep.still_path ? `${TMDB_IMAGE_BASE}/w500${ep.still_path}` : null,
          voteAverage: typeof ep.vote_average === 'number' ? ep.vote_average : 0,
        }))
      : [];

    return res.json({ configured: true, episodes });
  });

  app.get('/api/subtitles/status', (_req: Request, res: Response) => {
    res.json({ configured: getOpenSubtitlesCredential().length > 0 });
  });

  app.get('/api/subtitles/search', async (req: Request, res: Response) => {
    const apiKey = getOpenSubtitlesCredential();
    if (!apiKey) {
      return res.status(503).json({
        configured: false,
        tracks: [],
        error: 'OPENSUBTITLES_API_KEY is not configured.',
      });
    }

    const query = typeof req.query.query === 'string' ? req.query.query.trim() : '';
    if (query.length > 120) {
      return res.status(400).json({ error: 'Subtitle search query exceeds maximum length.' });
    }

    const tmdbId = req.query.tmdbId ? parsePositiveInt(req.query.tmdbId) : null;
    if (req.query.tmdbId && tmdbId === null) {
      return res.status(400).json({ error: 'Invalid tmdbId parameter.' });
    }

    const season = req.query.season ? parsePositiveInt(req.query.season) : null;
    const episode = req.query.episode ? parsePositiveInt(req.query.episode) : null;
    const preferArabic = req.query.preferArabic !== 'false';
    const mediaType = req.query.type === 'episode' ? 'episode' : 'movie';

    const url = new URL(`${OPENSUBTITLES_BASE_URL}/subtitles`);
    url.searchParams.set('languages', preferArabic ? 'ar,en' : 'en,ar');
    url.searchParams.set('type', mediaType);
    if (tmdbId) url.searchParams.set('tmdb_id', String(tmdbId));
    if (query) url.searchParams.set('query', query);
    if (season) url.searchParams.set('season_number', String(season));
    if (episode) url.searchParams.set('episode_number', String(episode));

    try {
      const response = await fetch(url.toString(), {
        headers: {
          Accept: 'application/json',
          'Api-Key': apiKey,
          'User-Agent': 'NovaTV-Preview/0.3.0',
        },
      });
      if (!response.ok) {
        return res.status(response.status).json({
          configured: true,
          tracks: [],
          error: `OpenSubtitles returned HTTP ${response.status}.`,
        });
      }

      const payload = (await response.json()) as { data?: any[] };
      const items = Array.isArray(payload.data) ? payload.data.slice(0, 10) : [];
      const tracks = items.map((entry: any) => {
        const lang = entry?.attributes?.language || 'en';
        const firstFile = Array.isArray(entry?.attributes?.files) ? entry.attributes.files[0] : null;
        return {
          id: `os_${entry.id}`,
          label: `${lang.startsWith('ar') ? 'العربية' : lang.toUpperCase()} · ${entry?.attributes?.release || firstFile?.file_name || 'OpenSubtitles'}`,
          languageCode: lang,
          fileId: firstFile?.file_id ?? null,
          providerName: 'OpenSubtitles',
          isRtl: lang.toLowerCase().startsWith('ar'),
        };
      });

      return res.json({ configured: true, tracks });
    } catch {
      return res.status(502).json({
        configured: true,
        tracks: [],
        error: 'Unable to reach OpenSubtitles upstream service.',
      });
    }
  });

  if (process.env.NODE_ENV !== 'production') {
    const { createServer: createViteServer } = await import('vite');
    const vite = await createViteServer({
      server: { middlewareMode: true },
      appType: 'spa',
    });
    app.use(vite.middlewares);
  } else {
    const distDir = path.resolve(__dirname, 'dist');
    app.use(express.static(distDir));
    app.get('*', (_req: Request, res: Response) => {
      res.sendFile(path.join(distDir, 'index.html'));
    });
  }

  app.listen(PORT, '0.0.0.0', () => {
    console.log(`NOVA TV preview server listening on http://0.0.0.0:${PORT}`);
  });
}

startServer();
