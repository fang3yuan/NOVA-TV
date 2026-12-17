export type MediaKind = 'movie' | 'tv';

export interface CanonicalMediaTarget {
  mediaType: MediaKind;
  tmdbId: number;
  imdbId?: string | null;
  title: string;
  seasonNumber?: number;
  episodeNumber?: number;
  episodeTitle?: string | null;
}

export interface StreamSubtitleCandidate {
  url: string;
  label: string;
  languageCode: string;
}

export interface RawStreamCandidate {
  id?: string;
  providerId: string;
  providerName: string;
  providerKind?: 'stremio' | 'xtream' | 'iptv' | 'media_server' | 'web_embed';
  url: string;
  title?: string;
  name?: string;
  description?: string;
  resolution?: string | null;
  codec?: string | null;
  hdrFormat?: string | null;
  audioLayout?: string | null;
  container?: string | null;
  bingeGroup?: string | null;
  isAvailable?: boolean;
  isDirectPlayable?: boolean;
  isAdaptive?: boolean;
  isEmbed?: boolean;
  isVerifiedPlayable?: boolean;
  subtitles?: StreamSubtitleCandidate[];
  reliabilityScore?: number;
  headers?: Record<string, string>;
  headerToken?: string | null;
}

export interface StreamQualityScore {
  resolutionScore: number;
  codecScore: number;
  hdrScore: number;
  stabilityScore: number;
  availabilityScore: number;
  totalScore: number;
}

export interface RankedStreamSource {
  id: string;
  providerId: string;
  providerName: string;
  providerKind: 'stremio' | 'xtream' | 'iptv' | 'media_server' | 'web_embed';
  url: string;
  displayLabel: string;
  qualityBadge: string;
  resolution: '4K' | '1080p' | '720p' | '480p' | 'SD';
  codec: 'HEVC' | 'AV1' | 'VP9' | 'H264' | 'UNKNOWN';
  hdrFormat: 'Dolby Vision' | 'HDR10+' | 'HDR10' | 'HLG' | null;
  isAdaptive: boolean;
  isDirectPlayable: boolean;
  isEmbed: boolean;
  isVerifiedPlayable: boolean;
  subtitles: StreamSubtitleCandidate[];
  isAvailable: boolean;
  score: StreamQualityScore;
  headers?: Record<string, string>;
  headerToken?: string | null;
}

export interface PlaybackPreferences {
  prefer4k?: boolean;
  preferHdr?: boolean;
  supports4k?: boolean;
  supportsHevc?: boolean;
  supportsAv1?: boolean;
  supportsHdr?: boolean;
  preferBrowserCompatible?: boolean;
  preferredResolution?: 'AUTO' | '4K' | '1080p' | '720p' | '480p';
  rememberedProviderId?: string | null;
}

export function detectBrowserPlaybackCapabilities(): Pick<
  PlaybackPreferences,
  'supports4k' | 'supportsHevc' | 'supportsAv1' | 'supportsHdr' | 'preferBrowserCompatible'
> {
  if (typeof document === 'undefined') {
    return {
      supports4k: true,
      supportsHevc: true,
      supportsAv1: false,
      supportsHdr: true,
      preferBrowserCompatible: false,
    };
  }
  const vid = document.createElement('video');
  const canHevcNative =
    vid.canPlayType('video/mp4; codecs="hvc1.1.6.L93.B0"') !== '' ||
    vid.canPlayType('video/mp4; codecs="hev1.1.6.L93.B0"') !== '';
  const canHevcMse =
    typeof MediaSource !== 'undefined' &&
    typeof MediaSource.isTypeSupported === 'function' &&
    (MediaSource.isTypeSupported('video/mp4; codecs="hvc1.1.6.L93.B0"') ||
      MediaSource.isTypeSupported('video/mp4; codecs="hev1.1.6.L93.B0"'));
  const canAv1 =
    vid.canPlayType('video/mp4; codecs="av01.0.08M.08"') !== '' ||
    (typeof MediaSource !== 'undefined' &&
      typeof MediaSource.isTypeSupported === 'function' &&
      MediaSource.isTypeSupported('video/mp4; codecs="av01.0.08M.08"'));
  const supports4k =
    typeof window !== 'undefined'
      ? Math.max(window.screen?.width || 0, window.innerWidth || 0) >= 1920
      : true;
  return {
    supports4k,
    supportsHevc: canHevcNative || canHevcMse,
    supportsAv1: canAv1,
    supportsHdr: false,
    preferBrowserCompatible: true,
  };
}

export interface FailoverResult {
  action: 'next_source' | 'exhausted';
  nextSource: RankedStreamSource | null;
  attemptIndex: number;
  maxAttempts: number;
  failedUrls: string[];
  preservedPositionSec: number;
  messageAr: string;
}

/**
 * Builds strict canonical identifiers for Movies and TV Episodes.
 * Never returns a generic series ID as a fallback for an episode target.
 */
export function buildCanonicalIds(target: CanonicalMediaTarget): string[] {
  const cleanImdb = (target.imdbId || '').trim();
  const hasImdb = /^tt\d+$/i.test(cleanImdb);
  const tmdbKey = target.tmdbId > 0 ? `tmdb:${target.tmdbId}` : '';

  if (target.mediaType === 'tv') {
    const season = target.seasonNumber;
    const episode = target.episodeNumber;
    if (!season || season <= 0 || !episode || episode <= 0) {
      // Strictly reject generic series fallback when episode coordinates are absent
      return [];
    }
    const ids: string[] = [];
    if (hasImdb) {
      ids.push(`${cleanImdb}:${season}:${episode}`);
    }
    if (tmdbKey) {
      ids.push(`${tmdbKey}:${season}:${episode}`);
    }
    return ids;
  }

  const ids: string[] = [];
  if (hasImdb) ids.push(cleanImdb);
  if (tmdbKey) ids.push(tmdbKey);
  return ids;
}

/**
 * Normalizes resolution, codec, HDR, and adaptive container metadata from raw text/URL.
 */
export function parseStreamMetadata(raw: RawStreamCandidate): {
  resolution: RankedStreamSource['resolution'];
  codec: RankedStreamSource['codec'];
  hdrFormat: RankedStreamSource['hdrFormat'];
  isAdaptive: boolean;
  isDirectPlayable: boolean;
} {
  const combined = `${raw.name || ''} ${raw.title || ''} ${raw.description || ''} ${raw.resolution || ''} ${raw.codec || ''} ${raw.hdrFormat || ''} ${raw.url}`.toLowerCase();
  const urlLower = raw.url.trim().toLowerCase();

  const isAdaptive =
    raw.isAdaptive ??
    (urlLower.includes('.m3u8') ||
      urlLower.includes('.mpd') ||
      combined.includes('hls') ||
      combined.includes('dash') ||
      combined.includes('adaptive'));

  const isEmbed = Boolean(raw.isEmbed || raw.providerKind === 'web_embed');
  const isHttp = urlLower.startsWith('https://') || urlLower.startsWith('http://');
  const isPlayableExtension =
    isAdaptive ||
    isEmbed ||
    /\.(mp4|mkv|webm|ts|mov|avi|m4v)(\?|$)/i.test(urlLower) ||
    /\/(movie|series|live|api\/file)\//i.test(urlLower) ||
    urlLower.includes('stream');
  const isDirectPlayable =
    raw.isDirectPlayable ?? (isHttp && !urlLower.startsWith('magnet:') && isPlayableExtension);

  // Explicit height (2160p/1080p/720p/480p) beats addon brand words like "4KHDHub 1080p" (OpenStream rule)
  let resolution: RankedStreamSource['resolution'] = 'SD';
  const explicitHeightMatch = combined.match(/(?:^|\D)(2160|1440|1080|720|480|360)p/);
  if (explicitHeightMatch) {
    const h = Number.parseInt(explicitHeightMatch[1], 10);
    if (h >= 2160) resolution = '4K';
    else if (h >= 1080) resolution = '1080p';
    else if (h >= 720) resolution = '720p';
    else resolution = '480p';
  } else if (/(\b4k\b|uhd)/i.test(combined)) {
    resolution = '4K';
  } else if (/(\bfhd\b|full.?hd)/i.test(combined)) {
    resolution = '1080p';
  } else if (/(\bhd\b)/i.test(combined)) {
    resolution = '720p';
  } else if (/(\bsd\b)/i.test(combined)) {
    resolution = '480p';
  } else if (isAdaptive) {
    // Adaptive HLS/DASH master playlists dynamically scale up to 1080p/4K via Media3/HLS.js ABR
    resolution = '1080p';
  }

  let codec: RankedStreamSource['codec'] = 'UNKNOWN';
  if (/(hevc|h\.?265|x265)/i.test(combined)) {
    codec = 'HEVC';
  } else if (/(\bav1\b|av01)/i.test(combined)) {
    codec = 'AV1';
  } else if (/(\bvp9\b|vp09)/i.test(combined)) {
    codec = 'VP9';
  } else if (/(h\.?264|x264|avc)/i.test(combined)) {
    codec = 'H264';
  }

  let hdrFormat: RankedStreamSource['hdrFormat'] = null;
  if (/(dolby.?vision|\bdv\b|dovi)/i.test(combined)) {
    hdrFormat = 'Dolby Vision';
  } else if (/hdr10\+/i.test(combined)) {
    hdrFormat = 'HDR10+';
  } else if (/hdr10|\bhdr\b/i.test(combined)) {
    hdrFormat = 'HDR10';
  } else if (/\bhlg\b/i.test(combined)) {
    hdrFormat = 'HLG';
  }

  return { resolution, codec, hdrFormat, isAdaptive, isDirectPlayable };
}

function resolutionRankScore(
  resolution: RankedStreamSource['resolution'],
  prefs: PlaybackPreferences,
): number {
  const supports4k = prefs.supports4k ?? true;
  const prefer4k = prefs.prefer4k ?? true;
  const preferred = prefs.preferredResolution ?? 'AUTO';

  if (preferred === '1080p') {
    if (resolution === '1080p') return 420;
    if (resolution === '4K') return supports4k ? 340 : 120;
    if (resolution === '720p') return 260;
    if (resolution === '480p') return 140;
    return 80;
  }
  if (preferred === '720p') {
    if (resolution === '720p') return 420;
    if (resolution === '1080p') return 320;
    if (resolution === '480p') return 220;
    if (resolution === '4K') return 160;
    return 80;
  }

  // Default AUTO / highest compatible quality priority: 2160p/4K > 1080p > 720p > 480p
  switch (resolution) {
    case '4K':
      return supports4k && prefer4k ? 440 : supports4k ? 390 : 120;
    case '1080p':
      return 360;
    case '720p':
      return 260;
    case '480p':
      return 160;
    default:
      return 90;
  }
}

function codecCompatibilityScore(
  codec: RankedStreamSource['codec'],
  prefs: PlaybackPreferences,
): number {
  const supportsHevc = prefs.supportsHevc ?? true;
  const supportsAv1 = prefs.supportsAv1 ?? false;
  switch (codec) {
    case 'HEVC':
      return supportsHevc ? 70 : -180;
    case 'AV1':
      return supportsAv1 ? 75 : 20;
    case 'H264':
      return 60;
    case 'VP9':
      return 50;
    default:
      return 35;
  }
}

/**
 * Ranks compatible playback sources best-first and collapses adaptive HLS/DASH variants
 * pointing to the same master playlist URL into a single adaptive entry.
 */
export function rankStreamSources(
  candidates: RawStreamCandidate[],
  prefs: PlaybackPreferences = {},
): RankedStreamSource[] {
  const dedupedByUrl = new Map<string, RankedStreamSource>();

  for (const raw of candidates) {
    const cleanUrl = (raw.url || '').trim();
    if (!cleanUrl) continue;
    const isAvailable = raw.isAvailable ?? true;
    const parsed = parseStreamMetadata(raw);
    if (!parsed.isDirectPlayable || !isAvailable) continue;

    const isEmbed = Boolean(raw.isEmbed || raw.providerKind === 'web_embed');
    const isVerified = raw.isVerifiedPlayable ?? true;
    const resolutionScore = resolutionRankScore(parsed.resolution, prefs);
    const codecScore = codecCompatibilityScore(parsed.codec, prefs);
    const hdrCapable = (prefs.supportsHdr ?? true) && (prefs.preferHdr ?? true);
    const hdrScore = parsed.hdrFormat ? (hdrCapable ? 45 : 5) : 0;

    const isHttps = cleanUrl.toLowerCase().startsWith('https://');
    const urlPathLower = cleanUrl.toLowerCase().split('?')[0];
    const isMkv =
      urlPathLower.endsWith('.mkv') ||
      (raw.container || '').toLowerCase().includes('mkv') ||
      `${raw.title || ''} ${raw.description || ''}`.toLowerCase().includes('.mkv');
    const browserCompatBonus = prefs.preferBrowserCompatible
      ? parsed.isAdaptive || urlPathLower.endsWith('.mp4')
        ? 180
        : isMkv
          ? -240
          : 0
      : 0;
    const subtitleBonus = Array.isArray(raw.subtitles) && raw.subtitles.length > 0 ? 30 : 0;
    const rememberedBoost =
      prefs.rememberedProviderId && raw.providerId === prefs.rememberedProviderId ? 150 : 0;
    const nativeTierBonus = isEmbed ? 0 : 1200;
    const stabilityScore =
      nativeTierBonus +
      rememberedBoost +
      browserCompatBonus +
      subtitleBonus +
      (isVerified ? 80 : 0) +
      (isHttps ? 40 : 15) +
      (parsed.isAdaptive ? 35 : 15) +
      Math.min(40, Math.max(0, raw.reliabilityScore ?? 20));
    const availabilityScore = isAvailable ? 50 : -500;
    const totalScore = resolutionScore + codecScore + hdrScore + stabilityScore + availabilityScore;

    const qualityBadge = isEmbed
      ? 'مشغل سحابي تكيفي'
      : [
          parsed.isAdaptive ? `${parsed.resolution} تكيفي` : parsed.resolution,
          parsed.hdrFormat,
          parsed.codec !== 'UNKNOWN' ? parsed.codec : null,
        ]
          .filter(Boolean)
          .join(' • ');

    const labelPart = (raw.title || raw.name || '').trim();
    const displayLabel = labelPart
      ? isEmbed
        ? labelPart
        : `${raw.providerName} — ${labelPart}`
      : `${raw.providerName} (${qualityBadge || 'مباشر'})`;

    const ranked: RankedStreamSource = {
      id: raw.id || `${raw.providerId}:${cleanUrl}`,
      providerId: raw.providerId,
      providerName: raw.providerName,
      providerKind: raw.providerKind || (isEmbed ? 'web_embed' : 'stremio'),
      url: cleanUrl,
      displayLabel,
      qualityBadge: qualityBadge || parsed.resolution,
      resolution: parsed.resolution,
      codec: parsed.codec,
      hdrFormat: parsed.hdrFormat,
      isAdaptive: parsed.isAdaptive,
      isDirectPlayable: parsed.isDirectPlayable,
      isEmbed,
      isVerifiedPlayable: isVerified,
      subtitles: Array.isArray(raw.subtitles) ? raw.subtitles : [],
      isAvailable,
      score: {
        resolutionScore,
        codecScore,
        hdrScore,
        stabilityScore,
        availabilityScore,
        totalScore,
      },
      headers: raw.headers,
      headerToken: raw.headerToken ?? null,
    };

    const dedupKey = cleanUrl.toLowerCase();
    const existing = dedupedByUrl.get(dedupKey);
    if (!existing || ranked.score.totalScore > existing.score.totalScore) {
      dedupedByUrl.set(dedupKey, ranked);
    }
  }

  return Array.from(dedupedByUrl.values()).sort(
    (a, b) => b.score.totalScore - a.score.totalScore,
  );
}

/**
 * Queries multiple source adapters concurrently and isolates per-provider errors.
 */
export async function resolveSourcesConcurrently(
  providers: Array<{
    providerId: string;
    providerName: string;
    fetch: () => Promise<RawStreamCandidate[]>;
  }>,
  prefs: PlaybackPreferences = {},
): Promise<{
  rankedSources: RankedStreamSource[];
  providerErrors: Array<{ providerId: string; error: string }>;
}> {
  const settled = await Promise.allSettled(
    providers.map(async (provider) => {
      const items = await provider.fetch();
      return items.map((item) => ({
        ...item,
        providerId: item.providerId || provider.providerId,
        providerName: item.providerName || provider.providerName,
      }));
    }),
  );

  const candidates: RawStreamCandidate[] = [];
  const providerErrors: Array<{ providerId: string; error: string }> = [];

  settled.forEach((result, index) => {
    const provider = providers[index];
    if (result.status === 'fulfilled') {
      candidates.push(...result.value);
    } else {
      providerErrors.push({
        providerId: provider.providerId,
        error: result.reason instanceof Error ? result.reason.message : 'فشل جلب المصادر',
      });
    }
  });

  return {
    rankedSources: rankStreamSources(candidates, prefs),
    providerErrors,
  };
}

/**
 * Bounded automatic failover state machine:
 * - Marks failed URLs so they are never retried in the same session.
 * - Preserves intended playback position.
 * - Prevents infinite retry loops via maxAttempts.
 * - Never falls back to sample/demo videos.
 */
export class FailoverStateMachine {
  private readonly sources: RankedStreamSource[];
  private readonly maxAttempts: number;
  private readonly failedUrls = new Set<string>();
  private currentIndex = 0;
  private attemptCount = 1;

  constructor(sources: RankedStreamSource[], maxAttempts = 8) {
    this.sources = sources;
    this.maxAttempts = Math.max(1, Math.min(maxAttempts, Math.max(1, sources.length)));
  }

  get currentSource(): RankedStreamSource | null {
    return this.sources[this.currentIndex] ?? null;
  }

  get failedList(): string[] {
    return Array.from(this.failedUrls);
  }

  markFailedAndAdvance(preservedPositionSec: number): FailoverResult {
    const current = this.currentSource;
    if (current) {
      this.failedUrls.add(current.url);
    }

    if (this.attemptCount >= this.maxAttempts) {
      return {
        action: 'exhausted',
        nextSource: null,
        attemptIndex: this.attemptCount,
        maxAttempts: this.maxAttempts,
        failedUrls: this.failedList,
        preservedPositionSec,
        messageAr: 'تعذر تشغيل أي مصدر متوافق لهذا العمل. جرّب إضافة مصدر آخر من الإعدادات.',
      };
    }

    for (let i = 0; i < this.sources.length; i += 1) {
      const candidate = this.sources[i];
      if (!this.failedUrls.has(candidate.url)) {
        this.currentIndex = i;
        this.attemptCount += 1;
        return {
          action: 'next_source',
          nextSource: candidate,
          attemptIndex: this.attemptCount,
          maxAttempts: this.maxAttempts,
          failedUrls: this.failedList,
          preservedPositionSec,
          messageAr: `تعذر المصدر السابق — جارٍ التحويل تلقائياً إلى: ${candidate.providerName} (${candidate.qualityBadge})`,
        };
      }
    }

    return {
      action: 'exhausted',
      nextSource: null,
      attemptIndex: this.attemptCount,
      maxAttempts: this.maxAttempts,
      failedUrls: this.failedList,
      preservedPositionSec,
      messageAr: 'جميع المصادر المتاحة فشلت أثناء التشغيل. لا توجد مصادر بديلة.',
    };
  }
}

// ============================================================================
// Arabic Live TV Identification & Arabic-First Section Sorting
// ============================================================================

export interface ChannelSortableLike {
  id?: string;
  key?: string;
  name: string;
  language?: string | null;
  countryCode?: string | null;
  country?: string | null;
  sourceId?: string | null;
  rawGroupTitle?: string | null;
  isFeatured?: boolean;
  sortOrder?: number;
}

const ARAB_COUNTRY_CODES = new Set([
  'SA', 'AE', 'EG', 'QA', 'KW', 'BH', 'OM', 'JO', 'LB', 'MA',
  'TN', 'DZ', 'IQ', 'SY', 'PS', 'YE', 'SD', 'LY', 'MR', 'SO', 'DJ', 'KM',
]);

const ARABIC_SCRIPT_REGEX = /[\u0600-\u06FF]/;
const ARABIC_NAME_HINTS = [
  'mbc',
  'al jazeera',
  'aljazeera',
  'al arabiya',
  'alarabiya',
  'alhadath',
  'al hadath',
  'rotana',
  'bein',
  'ssc',
  'ad sports',
  'abu dhabi',
  'dubai',
  'sharjah',
  'sky news arabia',
  'trt arabi',
  'france 24 arabic',
  'bbc arabic',
  'dw arabic',
  'rt arabic',
  'cnbc arabia',
  'asharq',
  'dmc',
  'cbc',
  'on e',
  'ontime',
  'on time',
  'al hayah',
  'sada el balad',
  'nile tv',
  'nile drama',
  'nile sport',
  'nile cinema',
  'nile news',
  'maspero',
  'spacetoon',
  'baraem',
  'jeem',
  'majid',
  'iqraa',
  'al majd',
  'al jadeed',
  'aljadeed',
  'mtv lebanon',
  'lbc',
  'lbci',
  'roya',
  'oman tv',
  'kuwait tv',
  'qatar tv',
  'bahrain tv',
  'saudi',
  'aloula',
  'al aoula',
  'alikhbariya',
  'al ekhbariya',
  '2m',
  'arriadia',
  'arryadia',
  'nessma',
  'el hiwar',
  'echorouk',
  'ennahar',
  'alsumaria',
  'alsharqiya',
  'arabic',
  'arabia',
];

const ARABIC_HINT_PATTERNS: RegExp[] = ARABIC_NAME_HINTS.map((hint) => {
  const escaped = hint.replace(/[.*+?^${}()|[\]\\]/g, '\\$&').replace(/\s+/g, '\\s+');
  return new RegExp(`(?<![a-z0-9])${escaped}(?![a-z0-9])`, 'i');
});

export function matchesArabicChannelHint(text: string): boolean {
  if (!text) return false;
  return ARABIC_HINT_PATTERNS.some((re) => re.test(text));
}

export function hasExplicitNonArabOriginMarker(channel: ChannelSortableLike): boolean {
  const cc = (channel.countryCode || channel.country || '').trim().toUpperCase();
  if (cc && cc.length === 2 && cc !== 'XX' && !ARAB_COUNTRY_CODES.has(cc)) {
    return true;
  }
  const lowerName = (channel.name || '').toLowerCase();
  return /\b(romania|romance|bulgaria|poland|hungary|czech|slovakia|ukraine|russia|turkiye|turkey|france|germany|spain|italy|portugal|brazil|mexico|india|pakistan|korea|japan|china|uk|usa)\b/i.test(
    lowerName,
  );
}

export function isArabicChannelPreview(channel: ChannelSortableLike): boolean {
  const haystack = `${channel.name} ${channel.rawGroupTitle || ''}`;
  if (ARABIC_SCRIPT_REGEX.test(haystack)) return true;

  if (matchesArabicChannelHint(haystack)) return true;

  const cc = (channel.countryCode || channel.country || '').trim().toUpperCase();
  if (ARAB_COUNTRY_CODES.has(cc)) return true;

  if ((channel.sourceId || '').toLowerCase() === 'iptv_org_arabic') return true;

  // Reject stale poisoned "Arabic" language tags on unmistakably Romanian/European channels
  if (hasExplicitNonArabOriginMarker(channel)) return false;

  const lang = (channel.language || '').trim().toLowerCase();
  return (
    lang === 'arabic' ||
    lang === 'ar' ||
    lang === 'ara' ||
    lang.includes('arab') ||
    lang.includes('عرب')
  );
}

export function sortChannelsArabicFirst<T extends ChannelSortableLike>(channels: T[]): T[] {
  const getArabicPriorityTier = (ch: ChannelSortableLike): number => {
    if (!isArabicChannelPreview(ch)) return 3;
    const haystack = `${ch.name} ${ch.rawGroupTitle || ''}`;
    const lower = haystack.toLowerCase();
    const isEnglishBranch = /\benglish\b/i.test(lower);
    if (ARABIC_SCRIPT_REGEX.test(haystack)) return 0;
    if (!isEnglishBranch && matchesArabicChannelHint(haystack)) return 0;
    if (!isEnglishBranch) return 1;
    return 2;
  };

  return [...channels].sort((a, b) => {
    const tierDiff = getArabicPriorityTier(a) - getArabicPriorityTier(b);
    if (tierDiff !== 0) return tierDiff;

    const aFeatured = a.isFeatured ? 0 : 1;
    const bFeatured = b.isFeatured ? 0 : 1;
    if (aFeatured !== bFeatured) return aFeatured - bFeatured;

    const orderDiff = (a.sortOrder ?? 999) - (b.sortOrder ?? 999);
    if (orderDiff !== 0) return orderDiff;

    return a.name.localeCompare(b.name, 'ar');
  });
}
