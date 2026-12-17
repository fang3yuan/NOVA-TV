import crypto from 'node:crypto';
import fs from 'node:fs';
import { createRequire } from 'node:module';
import path from 'node:path';
import type { CanonicalMediaTarget, RawStreamCandidate, StreamSubtitleCandidate } from './src/utils/findAndPlay';
import {
  buildWebEmbedUrl,
  OPENSTREAM_WEB_ROUTES,
  parseExplicitStreamResolution,
  ResolvedStreamMemoryCache,
} from './src/utils/openStreamResolver';

export interface UpstreamHeaderProfile {
  referer?: string;
  origin?: string;
  userAgent?: string;
}

interface StoredHeaderProfile extends UpstreamHeaderProfile {
  expiresAtMs: number;
}

const DEFAULT_EXTRACTOR_UA =
  'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/134.0.0.0 Safari/537.36';

const AD_DOMAIN_PATTERNS = [
  'adsco.re',
  'yamaexchange.com',
  'doubleclick.net',
  'googlesyndication.com',
  'googletagmanager.com',
  'mc.yandex.ru',
  'popads.net',
  'onclickalgo.com',
  'acscdn.com',
  'clvrnlsxiazkp.site',
  'alchemmauls.com',
  'histats.com',
  'tsyndicate.com',
  'realsrv.com',
];

const CHROMIUM_EXECUTABLE_CANDIDATES = [
  process.env.PLAYWRIGHT_CHROMIUM_EXECUTABLE_PATH || '',
  '/ms-playwright/chrome-headless-shell-linux64/chrome-headless-shell',
].filter(Boolean);

/**
 * Bounded TTL store for upstream Referer/Origin/User-Agent headers extracted server-side.
 * Prevents exposing raw header injection parameters on proxy query strings.
 */
export class HeaderTokenStore {
  private readonly byToken = new Map<string, StoredHeaderProfile>();
  private readonly tokenByFingerprint = new Map<string, string>();

  constructor(
    private readonly ttlMs = 45 * 60_000,
    private readonly maxEntries = 300,
    private readonly nowMs: () => number = () => Date.now(),
  ) {}

  store(profile: UpstreamHeaderProfile): string | null {
    const cleanReferer = profile.referer?.replace(/[\r\n]/g, '').trim() || undefined;
    const cleanOrigin = profile.origin?.replace(/[\r\n]/g, '').trim() || undefined;
    const cleanUa = profile.userAgent?.replace(/[\r\n]/g, '').trim() || undefined;
    if (!cleanReferer && !cleanOrigin && !cleanUa) return null;

    const fingerprint = `${cleanReferer || ''}|${cleanOrigin || ''}|${cleanUa || ''}`;
    const existingToken = this.tokenByFingerprint.get(fingerprint);
    if (existingToken) {
      const existing = this.byToken.get(existingToken);
      if (existing && existing.expiresAtMs > this.nowMs()) {
        existing.expiresAtMs = this.nowMs() + this.ttlMs;
        return existingToken;
      }
    }

    if (this.byToken.size >= this.maxEntries) {
      const oldestToken = this.byToken.keys().next().value;
      if (oldestToken) {
        this.byToken.delete(oldestToken);
      }
    }

    const token = crypto.randomBytes(12).toString('hex');
    this.byToken.set(token, {
      referer: cleanReferer,
      origin: cleanOrigin,
      userAgent: cleanUa,
      expiresAtMs: this.nowMs() + this.ttlMs,
    });
    this.tokenByFingerprint.set(fingerprint, token);
    return token;
  }

  resolve(token: string | undefined | null): UpstreamHeaderProfile | null {
    if (!token || typeof token !== 'string' || !/^[a-f0-9]{16,48}$/i.test(token)) {
      return null;
    }
    const entry = this.byToken.get(token);
    if (!entry) return null;
    if (entry.expiresAtMs <= this.nowMs()) {
      this.byToken.delete(token);
      return null;
    }
    return {
      referer: entry.referer,
      origin: entry.origin,
      userAgent: entry.userAgent,
    };
  }
}

export const streamHeaderTokenStore = new HeaderTokenStore();

const extractedRouteCache = new ResolvedStreamMemoryCache<RawStreamCandidate[]>(8 * 60_000, 36);
const inFlightExtractions = new Map<string, Promise<RawStreamCandidate[]>>();

let sharedBrowserPromise: Promise<any> | null = null;
let sharedBrowserRef: any = null;
let browserIdleTimer: ReturnType<typeof setTimeout> | null = null;

function bumpBrowserIdleShutdown() {
  if (browserIdleTimer) clearTimeout(browserIdleTimer);
  browserIdleTimer = setTimeout(() => {
    const b = sharedBrowserRef;
    sharedBrowserRef = null;
    sharedBrowserPromise = null;
    if (b && typeof b.close === 'function') {
      b.close().catch(() => undefined);
    }
  }, 5 * 60_000);
  browserIdleTimer?.unref?.();
}

function loadPlaywrightChromium(): { launch: (opts: any) => Promise<any> } | null {
  try {
    const req = createRequire(import.meta.url || path.join(process.cwd(), 'package.json'));
    const modPaths = [
      'playwright-core',
      '/usr/local/share/bun-global/node_modules/playwright-core',
    ];
    for (const p of modPaths) {
      try {
        const mod = req(p) as { chromium?: { launch: (opts: any) => Promise<any> } };
        if (mod?.chromium) return mod.chromium;
      } catch {
        // Try next resolution path
      }
    }
    return null;
  } catch {
    return null;
  }
}

async function getExtractorBrowser(): Promise<any | null> {
  if (sharedBrowserRef && sharedBrowserRef.isConnected?.()) {
    bumpBrowserIdleShutdown();
    return sharedBrowserRef;
  }
  if (!sharedBrowserPromise) {
    sharedBrowserPromise = (async () => {
      const chromium = loadPlaywrightChromium();
      if (!chromium) return null;
      const executablePath = CHROMIUM_EXECUTABLE_CANDIDATES.find((p) => {
        try {
          return fs.existsSync(p);
        } catch {
          return false;
        }
      });
      const browser = await chromium.launch({
        headless: true,
        ...(executablePath ? { executablePath } : {}),
        args: [
          '--no-sandbox',
          '--disable-setuid-sandbox',
          '--disable-dev-shm-usage',
          '--disable-gpu',
        ],
      });
      sharedBrowserRef = browser;
      browser.on?.('disconnected', () => {
        if (sharedBrowserRef === browser) {
          sharedBrowserRef = null;
          sharedBrowserPromise = null;
        }
      });
      bumpBrowserIdleShutdown();
      return browser;
    })().catch(() => {
      sharedBrowserPromise = null;
      sharedBrowserRef = null;
      return null;
    });
  }
  return sharedBrowserPromise;
}

function isBlockedAdHost(rawUrl: string): boolean {
  try {
    const host = new URL(rawUrl).hostname.toLowerCase();
    return AD_DOMAIN_PATTERNS.some((d) => host === d || host.endsWith(`.${d}`));
  } catch {
    return false;
  }
}

function normalizeSubtitleLangCode(label: string): string {
  const lower = label.trim().toLowerCase();
  if (lower.includes('arab') || lower.includes('عرب') || lower === 'ar' || lower === 'ara') return 'ar';
  if (lower.includes('english') || lower === 'en' || lower === 'eng') return 'en';
  if (lower.includes('french') || lower.includes('français') || lower === 'fr') return 'fr';
  if (lower.includes('spanish') || lower === 'es') return 'es';
  if (lower.includes('turkish') || lower === 'tr') return 'tr';
  return lower.slice(0, 8) || 'und';
}

export async function fetchOpenStreamSubtitles(target: CanonicalMediaTarget): Promise<StreamSubtitleCandidate[]> {
  if (!target.tmdbId || target.tmdbId <= 0) return [];
  const suffix =
    target.mediaType === 'tv' && target.seasonNumber && target.episodeNumber
      ? `tv/${target.tmdbId}/${target.seasonNumber}/${target.episodeNumber}`
      : target.mediaType === 'movie'
        ? `movie/${target.tmdbId}`
        : null;
  if (!suffix) return [];

  const endpoints = [
    `https://sub.vdrk.site/v2/${suffix}`,
    `https://sub.vdrk.site/v1/${suffix}`,
  ];

  const collected = new Map<string, StreamSubtitleCandidate>();
  await Promise.allSettled(
    endpoints.map(async (ep) => {
      const resp = await fetch(ep, {
        headers: { Accept: 'application/json', 'User-Agent': DEFAULT_EXTRACTOR_UA },
        signal: AbortSignal.timeout(3_500),
      });
      if (!resp.ok) return;
      const list = (await resp.json()) as Array<{ label?: string; file?: string; url?: string }>;
      if (!Array.isArray(list)) return;
      for (const item of list) {
        const fileUrl = (item?.file || item?.url || '').trim();
        if (!/^https?:\/\//i.test(fileUrl)) continue;
        const label = (item?.label || 'Subtitle').trim();
        const languageCode = normalizeSubtitleLangCode(label);
        if (!collected.has(fileUrl)) {
          collected.set(fileUrl, {
            url: fileUrl,
            label: languageCode === 'ar' ? `العربية · ${label}` : label,
            languageCode,
          });
        }
      }
    }),
  );

  return Array.from(collected.values()).sort((a, b) => {
    const aScore = a.languageCode === 'ar' ? 0 : a.languageCode === 'en' ? 1 : 2;
    const bScore = b.languageCode === 'ar' ? 0 : b.languageCode === 'en' ? 1 : 2;
    return aScore - bScore;
  });
}

async function sniffSingleRoute(
  browser: any,
  route: (typeof OPENSTREAM_WEB_ROUTES)[number],
  targetUrl: string,
  sharedSubtitles: StreamSubtitleCandidate[],
): Promise<RawStreamCandidate[]> {
  const context = await browser.newContext({
    userAgent: DEFAULT_EXTRACTOR_UA,
    viewport: { width: 1280, height: 720 },
    ignoreHTTPSErrors: false,
  });

  const capturedStreams = new Map<
    string,
    {
      url: string;
      isHls: boolean;
      referer: string;
      origin: string;
      resolutionHint: string;
      isMaster: boolean;
    }
  >();
  const capturedSubs = new Map<string, StreamSubtitleCandidate>(
    sharedSubtitles.map((s) => [s.url, s]),
  );

  try {
    await context.route('**/*', (reqRoute: any) => {
      const req = reqRoute.request();
      const url = req.url();
      const rType = req.resourceType();
      if (isBlockedAdHost(url) || rType === 'image' || rType === 'font') {
        return reqRoute.abort().catch(() => undefined);
      }
      return reqRoute.continue().catch(() => undefined);
    });

    const page = await context.newPage();
    context.on('page', (popup: any) => {
      if (popup && popup !== page) {
        popup.close?.().catch(() => undefined);
      }
    });
    page.setDefaultTimeout(7_000);

    let firstStreamCapturedAt = 0;

    page.on('response', async (resp: any) => {
      try {
        const status = resp.status();
        if (status < 200 || status >= 300) return;
        const url = resp.url();
        if (!/^https?:\/\//i.test(url) || isBlockedAdHost(url)) return;

        const headers = resp.headers() || {};
        const ct = (headers['content-type'] || '').toLowerCase();
        const lower = url.toLowerCase();

        // Capture VTT/SRT subtitle files directly
        if (
          lower.includes('.vtt') ||
          lower.includes('.srt') ||
          ct.includes('text/vtt') ||
          ct.includes('subrip')
        ) {
          const decodedLabel = decodeURIComponent(url.split('/').pop()?.split('?')[0] || 'Subtitle')
            .replace(/\.(vtt|srt)$/i, '')
            .trim();
          const languageCode = normalizeSubtitleLangCode(decodedLabel);
          if (!capturedSubs.has(url)) {
            capturedSubs.set(url, {
              url,
              label: languageCode === 'ar' ? `العربية · ${decodedLabel}` : decodedLabel || 'Subtitle',
              languageCode,
            });
          }
          return;
        }

        // Capture subtitle API payloads (e.g. sub.vdrk.site)
        if (lower.includes('sub.vdrk.site') && ct.includes('json')) {
          const json = await resp.json().catch(() => null);
          if (Array.isArray(json)) {
            for (const s of json) {
              const fileUrl = typeof s?.file === 'string' ? s.file.trim() : '';
              if (!/^https?:\/\//i.test(fileUrl) || capturedSubs.has(fileUrl)) continue;
              const label = typeof s?.label === 'string' ? s.label.trim() : 'Subtitle';
              const languageCode = normalizeSubtitleLangCode(label);
              capturedSubs.set(fileUrl, {
                url: fileUrl,
                label: languageCode === 'ar' ? `العربية · ${label}` : label,
                languageCode,
              });
            }
          }
          return;
        }

        const isHls =
          lower.includes('.m3u8') ||
          ct.includes('mpegurl') ||
          ct.includes('application/x-mpegurl');
        const isDirectMp4 =
          !isHls &&
          (lower.split('?')[0].endsWith('.mp4') || ct.startsWith('video/mp4'));

        if (!isHls && !isDirectMp4) return;
        if (ct.includes('text/html')) return;

        if (isHls) {
          const bodyText = await resp.text().catch(() => '');
          if (!bodyText.trimStart().startsWith('#EXTM3U')) return;
          const isMaster = bodyText.includes('#EXT-X-STREAM-INF');
          const reqHeaders = resp.request()?.headers?.() || {};
          const pageOrigin = new URL(targetUrl).origin;
          const referer = reqHeaders.referer || `${pageOrigin}/`;
          const origin = reqHeaders.origin || pageOrigin;

          if (!firstStreamCapturedAt) firstStreamCapturedAt = Date.now();
          capturedStreams.set(url, {
            url,
            isHls: true,
            referer,
            origin,
            resolutionHint: lower.includes('1080') ? '1080p' : lower.includes('720') ? '720p' : '1080p',
            isMaster,
          });
          return;
        }

        const len = Number.parseInt(headers['content-length'] || '0', 10);
        if (Number.isFinite(len) && len > 0 && len < 250_000) {
          // Ignore tiny video ad bumpers
          return;
        }
        const reqHeaders = resp.request()?.headers?.() || {};
        const pageOrigin = new URL(targetUrl).origin;
        if (!firstStreamCapturedAt) firstStreamCapturedAt = Date.now();
        capturedStreams.set(url, {
          url,
          isHls: false,
          referer: reqHeaders.referer || `${pageOrigin}/`,
          origin: reqHeaders.origin || pageOrigin,
          resolutionHint: parseExplicitStreamResolution(url),
          isMaster: false,
        });
      } catch {
        // Ignore individual response inspection errors
      }
    });

    await page.goto(targetUrl, { waitUntil: 'domcontentloaded', timeout: 7_500 }).catch(() => undefined);

    const deadline = Date.now() + 5_500;
    let clickedPlay = false;
    while (Date.now() < deadline) {
      if (firstStreamCapturedAt > 0 && Date.now() - firstStreamCapturedAt >= 900) {
        break;
      }
      if (!clickedPlay && capturedStreams.size === 0) {
        clickedPlay = true;
        await page
          .evaluate(() => {
            const btn = document.querySelector(
              'button[aria-label*="play" i], [class*="play" i], .jw-display-icon-container, video',
            ) as HTMLElement | null;
            btn?.click?.();
          })
          .catch(() => undefined);
      }
      await new Promise((r) => setTimeout(r, 350));
    }

    const subtitleList = Array.from(capturedSubs.values()).sort((a, b) => {
      const aScore = a.languageCode === 'ar' ? 0 : a.languageCode === 'en' ? 1 : 2;
      const bScore = b.languageCode === 'ar' ? 0 : b.languageCode === 'en' ? 1 : 2;
      return aScore - bScore;
    });

    const streams = Array.from(capturedStreams.values());
    const masters = streams.filter((s) => s.isMaster);
    const preferredStreams = masters.length > 0 ? masters : streams;

    return preferredStreams.slice(0, 3).map((s, idx) => {
      const token = streamHeaderTokenStore.store({
        referer: s.referer,
        origin: s.origin,
        userAgent: DEFAULT_EXTRACTOR_UA,
      });
      return {
        id: `openstream_extracted_${route.id}_${idx}_${Date.now()}`,
        providerId: `openstream_${route.id}`,
        providerName: route.name,
        providerKind: 'stremio',
        url: s.url,
        title: `${route.name} · ${s.isHls ? 'بث HLS مباشر تكيفي' : 'بث MP4 مباشر'}`,
        description: route.descriptionAr,
        resolution: s.isMaster ? '1080p' : s.resolutionHint,
        codec: 'H264',
        isAdaptive: s.isHls,
        isDirectPlayable: true,
        isEmbed: false,
        isVerifiedPlayable: true,
        reliabilityScore: Math.max(15, 40 - route.priority * 3),
        headerToken: token,
        subtitles: subtitleList,
      };
    });
  } finally {
    await context.close().catch(() => undefined);
  }
}

export async function extractDirectStreamsFromRoutes(
  target: CanonicalMediaTarget,
  blockedProviders: Set<string>,
): Promise<RawStreamCandidate[]> {
  if (!target.tmdbId || target.tmdbId <= 0) return [];
  if (target.mediaType === 'tv' && (!target.seasonNumber || !target.episodeNumber)) return [];

  const cacheKey = `${target.mediaType}|${target.tmdbId}|${target.seasonNumber || 0}x${target.episodeNumber || 0}`;
  const fingerprint = Array.from(blockedProviders).sort().join(',');
  const cached = extractedRouteCache.get(cacheKey, fingerprint);
  if (cached && cached.length > 0) return cached;

  const existingFlight = inFlightExtractions.get(cacheKey);
  if (existingFlight) return existingFlight;

  const task = (async (): Promise<RawStreamCandidate[]> => {
    const browser = await getExtractorBrowser();
    if (!browser) return [];

    const activeRoutes = OPENSTREAM_WEB_ROUTES.filter(
      (r) => !blockedProviders.has(`openstream_${r.id}`),
    );
    if (activeRoutes.length === 0) return [];

    const sharedSubtitlesPromise = fetchOpenStreamSubtitles(target).catch(() => []);
    const sharedSubtitles = await sharedSubtitlesPromise;

    // Batch 1: top 3 fast verified routes concurrently (VidRock, VidSrc.su, Mapple)
    const batch1 = activeRoutes.slice(0, 3);
    const settled1 = await Promise.allSettled(
      batch1.map((route) => {
        const url = buildWebEmbedUrl(route, target);
        return url ? sniffSingleRoute(browser, route, url, sharedSubtitles) : Promise.resolve([]);
      }),
    );

    const collected: RawStreamCandidate[] = [];
    for (const r of settled1) {
      if (r.status === 'fulfilled') collected.push(...r.value);
    }

    // Batch 2 fallback only if Batch 1 yielded no verified stream
    if (collected.length === 0 && activeRoutes.length > 3) {
      const batch2 = activeRoutes.slice(3, 6);
      const settled2 = await Promise.allSettled(
        batch2.map((route) => {
          const url = buildWebEmbedUrl(route, target);
          return url ? sniffSingleRoute(browser, route, url, sharedSubtitles) : Promise.resolve([]);
        }),
      );
      for (const r of settled2) {
        if (r.status === 'fulfilled') collected.push(...r.value);
      }
    }

    if (collected.length > 0) {
      extractedRouteCache.set(cacheKey, fingerprint, collected);
    }
    return collected;
  })();

  inFlightExtractions.set(cacheKey, task);
  try {
    return await task;
  } finally {
    inFlightExtractions.delete(cacheKey);
  }
}
