import React, { useCallback, useEffect, useRef, useState } from 'react';
import {
  ArrowDown,
  ArrowLeft,
  ArrowRight,
  ArrowUp,
  Bookmark,
  Film,
  Home,
  Info,
  KeyRound,
  Loader2,
  Play,
  RefreshCw,
  RotateCcw,
  Search,
  Settings,
  Tv,
  WifiOff,
} from 'lucide-react';
import { NovaLogo } from './NovaLogo';
import { LiveTvPreview } from './LiveTvPreview';
import {
  PreviewAddonEntry,
  PreviewPlaylistSummary,
  PreviewXtreamAccount,
  SettingsPreview,
} from './SettingsPreview';
import {
  formatSecDuration,
  LiveChannelQueuePreview,
  PlayerSubtitlePreferences,
  PreviewPlayerLaunchRequest,
  PreviewVideoPlayer,
} from './PreviewVideoPlayer';
import {
  buildCanonicalIds,
  detectBrowserPlaybackCapabilities,
  PlaybackPreferences,
  RankedStreamSource,
  rankStreamSources,
  RawStreamCandidate,
} from '../utils/findAndPlay';
import {
  OPENSTREAM_WEB_ROUTES,
  ProviderCircuitBreaker,
  ResolvedStreamMemoryCache,
} from '../utils/openStreamResolver';

export type DestinationId = 'home' | 'search' | 'live_tv' | 'movies' | 'my_list' | 'settings';
type FocusZone = 'rail' | 'content' | 'detail' | 'exit_dialog';

interface NavItem {
  id: DestinationId;
  label: string;
  icon: React.ComponentType<{ className?: string }>;
}

const NAV_ITEMS: NavItem[] = [
  { id: 'home', label: 'الرئيسية', icon: Home },
  { id: 'search', label: 'بحث', icon: Search },
  { id: 'live_tv', label: 'البث المباشر', icon: Tv },
  { id: 'movies', label: 'الأفلام والمسلسلات', icon: Film },
  { id: 'my_list', label: 'قائمتي', icon: Bookmark },
  { id: 'settings', label: 'الإعدادات', icon: Settings },
];

interface MediaItem {
  id: number;
  mediaType: 'movie' | 'tv';
  mediaKey: string;
  title: string;
  overview: string;
  posterUrl: string | null;
  backdropUrl: string | null;
  releaseDate: string;
  releaseYear: string;
  voteAverage: number;
}

interface Genre {
  id: number;
  name: string;
}

interface CastMember {
  id: number;
  name: string;
  character: string;
  profileUrl: string | null;
}

interface SeasonSummary {
  seasonNumber: number;
  name: string;
  episodeCount: number;
}

interface EpisodeItem {
  id: number;
  episodeNumber: number;
  seasonNumber: number;
  name: string;
  overview: string;
  airDate: string;
  runtimeMinutes: number | null;
  stillUrl: string | null;
}

interface MediaDetails extends MediaItem {
  imdbId?: string | null;
  runtimeLabel: string;
  genres: Genre[];
  cast: CastMember[];
  seasons: SeasonSummary[];
}

interface AddonCatalogItemPreview {
  id: string;
  type: string;
  name: string;
  posterUrl: string | null;
  backdropUrl: string | null;
  description: string;
  releaseInfo: string;
  rating: string;
}

interface XtreamVodItemPreview {
  streamId: number;
  name: string;
  posterUrl: string | null;
  containerExtension: string;
  streamUrl: string;
}

interface XtreamSeriesPreview {
  seriesId: number;
  name: string;
  posterUrl: string | null;
  releaseDate: string;
  rating: number;
}

interface XtreamEpisodePreview {
  id: string;
  seasonNumber: number;
  episodeNumber: number;
  title: string;
  durationLabel: string;
  streamUrl: string;
}

const RESOLUTIONS = ['تلقائي (حسب الشاشة)', '4K فائق الوضوح', '1080p عالي الدقة'] as const;
const AUDIO_MODES = ['تمرير صوت تلقائي', 'ستيريو PCM', 'صوت محيطي Dolby'] as const;
const METADATA_LANGUAGES = [
  { label: 'العربية (ar-SA)', code: 'ar-SA' },
  { label: 'English (en-US)', code: 'en-US' },
  { label: 'Français (fr-FR)', code: 'fr-FR' },
  { label: 'Español (es-ES)', code: 'es-ES' },
] as const;

const FAVORITES_STORAGE_KEY = 'nova_tv_favorites_v1';
const RECENT_STORAGE_KEY = 'nova_tv_recent_v1';
const WATCH_PROGRESS_STORAGE_KEY = 'nova_tv_watch_progress_v1';
const SUBTITLE_PREFS_STORAGE_KEY = 'nova_tv_subtitle_prefs_v1';
const ADDONS_STORAGE_KEY = 'nova_tv_addons_v1';
const IPTV_PLAYLISTS_STORAGE_KEY = 'nova_tv_iptv_playlists_v1';
const OPENSTREAM_ENABLED_STORAGE_KEY = 'nova_tv_openstream_enabled_v1';
const REMEMBERED_PROVIDERS_STORAGE_KEY = 'nova_tv_last_working_provider_v1';

interface WatchProgressRecord {
  mediaKey: string;
  tmdbId: number;
  mediaType: 'movie' | 'tv';
  title: string;
  subtitleLabel: string;
  posterUrl: string | null;
  backdropUrl: string | null;
  streamUrl: string;
  positionSec: number;
  durationSec: number;
  updatedAt: number;
}

function readStoredList(key: string): MediaItem[] {
  try {
    const raw = localStorage.getItem(key);
    return raw ? (JSON.parse(raw) as MediaItem[]) : [];
  } catch {
    return [];
  }
}

function readStoredWatchProgress(): WatchProgressRecord[] {
  try {
    const raw = localStorage.getItem(WATCH_PROGRESS_STORAGE_KEY);
    return raw ? (JSON.parse(raw) as WatchProgressRecord[]) : [];
  } catch {
    return [];
  }
}

function readStoredSubtitlePrefs(): PlayerSubtitlePreferences {
  const defaults: PlayerSubtitlePreferences = {
    preferArabicSubtitles: true,
    subtitleFontSize: 'Medium',
    subtitleColor: 'Crisp White',
    subtitleSyncOffsetMs: 0,
    subtitleAddonUrl: '',
  };
  try {
    const raw = localStorage.getItem(SUBTITLE_PREFS_STORAGE_KEY);
    return raw ? { ...defaults, ...(JSON.parse(raw) as Partial<PlayerSubtitlePreferences>) } : defaults;
  } catch {
    return defaults;
  }
}

export const TvSimulator: React.FC = () => {
  const [activeScreen, setActiveScreen] = useState<DestinationId>('home');
  const [focusZone, setFocusZone] = useState<FocusZone>('content');
  const [railIndex, setRailIndex] = useState<number>(0);
  const [lastRemoteAction, setLastRemoteAction] = useState<string>('جاهز · استخدم الأسهم أو جهاز التحكم');

  // Persisted Favorites, Recently Viewed & Watch Progress
  const [favorites, setFavorites] = useState<MediaItem[]>(() => readStoredList(FAVORITES_STORAGE_KEY));
  const [recentlyViewed, setRecentlyViewed] = useState<MediaItem[]>(() =>
    readStoredList(RECENT_STORAGE_KEY)
  );
  const [watchProgressList, setWatchProgressList] = useState<WatchProgressRecord[]>(() =>
    readStoredWatchProgress()
  );

  // Home state
  const [homeLoading, setHomeLoading] = useState<boolean>(true);
  const [tmdbConfigured, setTmdbConfigured] = useState<boolean>(true);
  const [openSubtitlesConfigured, setOpenSubtitlesConfigured] = useState<boolean>(false);
  const [homeError, setHomeError] = useState<string | null>(null);
  const [featuredMovie, setFeaturedMovie] = useState<MediaItem | null>(null);
  const [trendingMovies, setTrendingMovies] = useState<MediaItem[]>([]);
  const [popularSeries, setPopularSeries] = useState<MediaItem[]>([]);
  const [recommendedCategories, setRecommendedCategories] = useState<Genre[]>([]);

  // Movies & Series browser state
  const [moviesSourceTab, setMoviesSourceTab] = useState<'tmdb' | 'addons' | 'xtream'>('tmdb');
  const [catalogType, setCatalogType] = useState<'movie' | 'tv'>('movie');
  const [selectedGenre, setSelectedGenre] = useState<Genre | null>(null);
  const [catalogGenres, setCatalogGenres] = useState<Genre[]>([]);
  const [catalogItems, setCatalogItems] = useState<MediaItem[]>([]);
  const [catalogLoading, setCatalogLoading] = useState<boolean>(false);
  const [catalogError, setCatalogError] = useState<string | null>(null);

  // Stremio Addons Catalog browser state
  const [selectedAddonCatalogKey, setSelectedAddonCatalogKey] = useState<string>('');
  const [addonCatalogItems, setAddonCatalogItems] = useState<AddonCatalogItemPreview[]>([]);
  const [addonCatalogLoading, setAddonCatalogLoading] = useState<boolean>(false);
  const [addonCatalogError, setAddonCatalogError] = useState<string | null>(null);

  // Xtream VOD & Series browser state
  const [xtreamVodType, setXtreamVodType] = useState<'vod' | 'series'>('vod');
  const [xtreamSessionPassword, setXtreamSessionPassword] = useState<string>('');
  const [xtreamMovies, setXtreamMovies] = useState<XtreamVodItemPreview[]>([]);
  const [xtreamSeriesList, setXtreamSeriesList] = useState<XtreamSeriesPreview[]>([]);
  const [selectedXtreamSeries, setSelectedXtreamSeries] = useState<XtreamSeriesPreview | null>(null);
  const [xtreamEpisodes, setXtreamEpisodes] = useState<XtreamEpisodePreview[]>([]);
  const [xtreamCatalogLoading, setXtreamCatalogLoading] = useState<boolean>(false);
  const [xtreamCatalogError, setXtreamCatalogError] = useState<string | null>(null);

  // Search state
  const [searchQuery, setSearchQuery] = useState<string>('');
  const [searchResults, setSearchResults] = useState<MediaItem[]>([]);
  const [searchLoading, setSearchLoading] = useState<boolean>(false);
  const [searchError, setSearchError] = useState<string | null>(null);
  const [hasSearched, setHasSearched] = useState<boolean>(false);

  // Detail & Find-and-Play automatic resolution state
  const [activeDetailTarget, setActiveDetailTarget] = useState<{
    mediaType: 'movie' | 'tv';
    id: number;
  } | null>(null);
  const [detailData, setDetailData] = useState<MediaDetails | null>(null);
  const [detailLoading, setDetailLoading] = useState<boolean>(false);
  const [detailError, setDetailError] = useState<string | null>(null);
  const [selectedSeason, setSelectedSeason] = useState<number | null>(null);
  const [episodes, setEpisodes] = useState<EpisodeItem[]>([]);
  const [episodesLoading, setEpisodesLoading] = useState<boolean>(false);

  const [resolvingPlayback, setResolvingPlayback] = useState<boolean>(false);
  const [resolvingTitle, setResolvingTitle] = useState<string>('');
  const [playbackFailureNotice, setPlaybackFailureNotice] = useState<{
    title: string;
    message: string;
  } | null>(null);
  const [addonSeriesPromptItem, setAddonSeriesPromptItem] = useState<MediaDetails | null>(null);
  const [promptSeasonInput, setPromptSeasonInput] = useState<number>(1);
  const [promptEpisodeInput, setPromptEpisodeInput] = useState<number>(1);

  const [activePlayerRequest, setActivePlayerRequest] = useState<PreviewPlayerLaunchRequest | null>(null);
  const [currentlyPlayingChannelKey, setCurrentlyPlayingChannelKey] = useState<string | null>(null);
  const [playerRemoteSignal, setPlayerRemoteSignal] = useState<{
    action: 'up' | 'down' | 'left' | 'right' | 'center' | 'back';
    tick: number;
  } | null>(null);

  // Settings & Addon / Xtream state
  const [resolutionIdx, setResolutionIdx] = useState<number>(0);
  const [audioIdx, setAudioIdx] = useState<number>(0);
  const [metadataLangIdx, setMetadataLangIdx] = useState<number>(0);
  const [useAddonMetadata, setUseAddonMetadata] = useState<boolean>(true);
  const [autoFocusRail, setAutoFocusRail] = useState<boolean>(false);
  const [reducedMotion, setReducedMotion] = useState<boolean>(false);
  const [subtitlePrefs, setSubtitlePrefs] = useState<PlayerSubtitlePreferences>(() =>
    readStoredSubtitlePrefs()
  );
  const [addons, setAddons] = useState<PreviewAddonEntry[]>(() => {
    try {
      const raw = localStorage.getItem(ADDONS_STORAGE_KEY);
      return raw ? (JSON.parse(raw) as PreviewAddonEntry[]) : [];
    } catch {
      return [];
    }
  });
  const [openStreamEnabled, setOpenStreamEnabled] = useState<boolean>(() => {
    try {
      const raw = localStorage.getItem(OPENSTREAM_ENABLED_STORAGE_KEY);
      return raw === null ? true : raw !== 'false';
    } catch {
      return true;
    }
  });
  const [rememberedProviders, setRememberedProviders] = useState<Record<string, string>>(() => {
    try {
      const raw = localStorage.getItem(REMEMBERED_PROVIDERS_STORAGE_KEY);
      return raw ? (JSON.parse(raw) as Record<string, string>) : {};
    } catch {
      return {};
    }
  });
  const [xtreamAccount, setXtreamAccount] = useState<PreviewXtreamAccount | null>(null);
  const streamCacheRef = useRef(new ResolvedStreamMemoryCache(10 * 60_000));
  const circuitBreakerRef = useRef(new ProviderCircuitBreaker(3, 60_000));

  const activeLangCode = METADATA_LANGUAGES[metadataLangIdx].code;

  useEffect(() => {
    try {
      localStorage.setItem(FAVORITES_STORAGE_KEY, JSON.stringify(favorites));
    } catch {
      // Ignore storage quota issues
    }
  }, [favorites]);

  useEffect(() => {
    try {
      localStorage.setItem(RECENT_STORAGE_KEY, JSON.stringify(recentlyViewed));
    } catch {
      // Ignore storage quota issues
    }
  }, [recentlyViewed]);

  useEffect(() => {
    try {
      localStorage.setItem(WATCH_PROGRESS_STORAGE_KEY, JSON.stringify(watchProgressList));
    } catch {
      // Ignore storage quota issues
    }
  }, [watchProgressList]);

  useEffect(() => {
    try {
      localStorage.setItem(SUBTITLE_PREFS_STORAGE_KEY, JSON.stringify(subtitlePrefs));
    } catch {
      // Ignore storage quota issues
    }
  }, [subtitlePrefs]);

  useEffect(() => {
    try {
      localStorage.setItem(ADDONS_STORAGE_KEY, JSON.stringify(addons));
    } catch {
      // Ignore storage quota issues
    }
  }, [addons]);

  useEffect(() => {
    try {
      localStorage.setItem(OPENSTREAM_ENABLED_STORAGE_KEY, String(openStreamEnabled));
    } catch {
      // Ignore storage quota issues
    }
  }, [openStreamEnabled]);

  useEffect(() => {
    try {
      localStorage.setItem(REMEMBERED_PROVIDERS_STORAGE_KEY, JSON.stringify(rememberedProviders));
    } catch {
      // Ignore storage quota issues
    }
  }, [rememberedProviders]);

  useEffect(() => {
    fetch('/api/subtitles/status')
      .then((r) => r.json())
      .then((d) => setOpenSubtitlesConfigured(Boolean(d?.configured)))
      .catch(() => setOpenSubtitlesConfigured(false));
  }, []);

  const toggleFavorite = useCallback((item: MediaItem) => {
    setFavorites((prev) => {
      const exists = prev.some((f) => f.mediaKey === item.mediaKey);
      return exists ? prev.filter((f) => f.mediaKey !== item.mediaKey) : [item, ...prev];
    });
  }, []);

  const recordRecentlyViewed = useCallback((item: MediaItem) => {
    setRecentlyViewed((prev) => [item, ...prev.filter((r) => r.mediaKey !== item.mediaKey)].slice(0, 20));
  }, []);

  const updateSubtitlePrefs = useCallback((patch: Partial<PlayerSubtitlePreferences>) => {
    setSubtitlePrefs((prev) => ({ ...prev, ...patch }));
  }, []);

  const saveWatchProgress = useCallback(
    (req: PreviewPlayerLaunchRequest, positionSec: number, durationSec: number, streamUrl: string) => {
      if (positionSec < 2) return;
      if (durationSec > 0 && positionSec / durationSec >= 0.95) {
        setWatchProgressList((prev) => prev.filter((p) => p.mediaKey !== req.mediaKey));
        return;
      }
      const next: WatchProgressRecord = {
        mediaKey: req.mediaKey,
        tmdbId: req.tmdbId,
        mediaType: req.mediaType,
        title: req.title,
        subtitleLabel: req.subtitleLabel,
        posterUrl: req.posterUrl,
        backdropUrl: req.backdropUrl,
        streamUrl,
        positionSec,
        durationSec,
        updatedAt: Date.now(),
      };
      setWatchProgressList((prev) => [next, ...prev.filter((p) => p.mediaKey !== req.mediaKey)].slice(0, 12));
    },
    []
  );

  const loadHome = useCallback(async () => {
    setHomeLoading(true);
    setHomeError(null);
    try {
      const res = await fetch(`/api/tmdb/home?lang=${encodeURIComponent(activeLangCode)}`);
      const data = await res.json();
      if (data.configured === false) {
        setTmdbConfigured(false);
        setHomeLoading(false);
        return;
      }
      if (!res.ok) {
        setHomeError(data.error || 'تعذر تحميل قائمة الأفلام والمسلسلات.');
        setHomeLoading(false);
        return;
      }
      setTmdbConfigured(true);
      setFeaturedMovie(data.featuredMovie ?? null);
      setTrendingMovies(data.trendingMovies ?? []);
      setPopularSeries(data.popularSeries ?? []);
      setRecommendedCategories(data.recommendedCategories ?? []);
      setHomeLoading(false);
    } catch {
      setHomeError('تعذر الاتصال بخدمة البيانات حالياً.');
      setHomeLoading(false);
    }
  }, [activeLangCode]);

  useEffect(() => {
    loadHome();
  }, [loadHome]);

  const loadCatalog = useCallback(
    async (type: 'movie' | 'tv', genre: Genre | null) => {
      setCatalogLoading(true);
      setCatalogError(null);
      try {
        const params = new URLSearchParams({
          mediaType: type,
          page: '1',
          lang: activeLangCode,
        });
        if (genre) params.set('genreId', String(genre.id));
        const res = await fetch(`/api/tmdb/discover?${params.toString()}`);
        const data = await res.json();
        if (data.configured === false) {
          setTmdbConfigured(false);
          setCatalogItems([]);
          setCatalogLoading(false);
          return;
        }
        if (!res.ok) {
          setCatalogError(data.error || 'تعذر تحميل المكتبة.');
          setCatalogLoading(false);
          return;
        }
        setTmdbConfigured(true);
        setCatalogItems(data.items ?? []);
        setCatalogGenres(data.genres ?? []);
        setCatalogLoading(false);
      } catch {
        setCatalogError('تعذر الاتصال بخدمة البيانات.');
        setCatalogLoading(false);
      }
    },
    [activeLangCode]
  );

  useEffect(() => {
    if (activeScreen === 'movies') {
      loadCatalog(catalogType, selectedGenre);
    }
  }, [activeScreen, catalogType, selectedGenre, loadCatalog]);

  const executeSearch = useCallback(
    async (q: string) => {
      const trimmed = q.trim();
      if (!trimmed) {
        setSearchResults([]);
        setHasSearched(false);
        return;
      }
      setSearchLoading(true);
      setSearchError(null);
      try {
        const res = await fetch(
          `/api/tmdb/search?query=${encodeURIComponent(trimmed)}&lang=${encodeURIComponent(activeLangCode)}`
        );
        const data = await res.json();
        if (data.configured === false) {
          setTmdbConfigured(false);
          setSearchResults([]);
          setHasSearched(true);
          setSearchLoading(false);
          return;
        }
        if (!res.ok) {
          setSearchError(data.error || 'تعذر إتمام البحث.');
          setSearchLoading(false);
          return;
        }
        setTmdbConfigured(true);
        setSearchResults(data.results ?? []);
        setHasSearched(true);
        setSearchLoading(false);
      } catch {
        setSearchError('تعذر الاتصال بخدمة البحث.');
        setSearchLoading(false);
      }
    },
    [activeLangCode]
  );

  const loadSeasonEpisodes = useCallback(
    async (seriesId: number, seasonNumber: number) => {
      setSelectedSeason(seasonNumber);
      setEpisodesLoading(true);
      try {
        const res = await fetch(
          `/api/tmdb/tv/${seriesId}/season/${seasonNumber}?lang=${encodeURIComponent(activeLangCode)}`
        );
        const data = await res.json();
        setEpisodes(res.ok ? data.episodes ?? [] : []);
      } catch {
        setEpisodes([]);
      } finally {
        setEpisodesLoading(false);
      }
    },
    [activeLangCode]
  );

  const openDetails = useCallback(
    async (item: MediaItem) => {
      setActiveDetailTarget({ mediaType: item.mediaType, id: item.id });
      setFocusZone('detail');
      setDetailLoading(true);
      setDetailError(null);
      setDetailData(null);
      setEpisodes([]);
      setSelectedSeason(null);
      setPlaybackFailureNotice(null);
      setLastRemoteAction(`تفاصيل ← ${item.title}`);

      try {
        const res = await fetch(
          `/api/tmdb/details/${item.mediaType}/${item.id}?lang=${encodeURIComponent(activeLangCode)}`
        );
        const data = await res.json();
        if (!res.ok) {
          setDetailError(data.error || 'تعذر تحميل تفاصيل العمل.');
          setDetailLoading(false);
          return;
        }
        const details = data.details as MediaDetails;
        setDetailData(details);
        recordRecentlyViewed(details);
        setDetailLoading(false);

        if (details.mediaType === 'tv' && details.seasons.length > 0) {
          const firstRegular =
            details.seasons.find((s) => s.seasonNumber > 0)?.seasonNumber ??
            details.seasons[0].seasonNumber;
          loadSeasonEpisodes(details.id, firstRegular);
        }
      } catch {
        setDetailError('تعذر الاتصال بخدمة البيانات.');
        setDetailLoading(false);
      }
    },
    [activeLangCode, loadSeasonEpisodes, recordRecentlyViewed]
  );

  const addonCatalogOptions = React.useMemo(() => {
    const opts: Array<{ key: string; addonUrl: string; addonName: string; type: string; id: string; label: string }> = [];
    for (const ad of addons) {
      if (!ad.isEnabled) continue;
      for (const cat of ad.catalogs || []) {
        if (cat.type !== 'movie' && cat.type !== 'series') continue;
        const key = `${ad.addonUrl}::${cat.type}::${cat.id}`;
        opts.push({
          key,
          addonUrl: ad.addonUrl,
          addonName: ad.name,
          type: cat.type,
          id: cat.id,
          label: `${ad.name} · ${cat.name} (${cat.type === 'series' ? 'مسلسلات' : 'أفلام'})`,
        });
      }
    }
    return opts;
  }, [addons]);

  const loadAddonCatalog = useCallback(
    async (opt: { addonUrl: string; type: string; id: string }) => {
      setAddonCatalogLoading(true);
      setAddonCatalogError(null);
      try {
        const res = await fetch('/api/addons/catalog', {
          method: 'POST',
          headers: { 'Content-Type': 'application/json' },
          body: JSON.stringify({ addonUrl: opt.addonUrl, type: opt.type, catalogId: opt.id }),
        });
        const data = await res.json();
        if (!res.ok) {
          setAddonCatalogError(data.error || 'تعذر تحميل كتالوج الإضافة.');
          setAddonCatalogItems([]);
          return;
        }
        setAddonCatalogItems(Array.isArray(data.items) ? data.items : []);
      } catch {
        setAddonCatalogError('تعذر الاتصال بكتالوج الإضافة.');
        setAddonCatalogItems([]);
      } finally {
        setAddonCatalogLoading(false);
      }
    },
    []
  );

  useEffect(() => {
    if (activeScreen !== 'movies' || moviesSourceTab !== 'addons') return;
    if (addonCatalogOptions.length === 0) {
      setAddonCatalogItems([]);
      return;
    }
    const matched =
      addonCatalogOptions.find((o) => o.key === selectedAddonCatalogKey) || addonCatalogOptions[0];
    if (matched.key !== selectedAddonCatalogKey) {
      setSelectedAddonCatalogKey(matched.key);
    }
    loadAddonCatalog(matched);
  }, [activeScreen, moviesSourceTab, addonCatalogOptions, selectedAddonCatalogKey, loadAddonCatalog]);

  const loadXtreamCatalog = useCallback(
    async (type: 'vod' | 'series') => {
      if (!xtreamAccount || !xtreamAccount.isEnabled || !xtreamSessionPassword) {
        setXtreamMovies([]);
        setXtreamSeriesList([]);
        return;
      }
      setXtreamCatalogLoading(true);
      setXtreamCatalogError(null);
      setSelectedXtreamSeries(null);
      setXtreamEpisodes([]);
      try {
        const res = await fetch('/api/xtream/catalog', {
          method: 'POST',
          headers: { 'Content-Type': 'application/json' },
          body: JSON.stringify({
            serverUrl: xtreamAccount.serverUrl,
            username: xtreamAccount.username,
            password: xtreamSessionPassword,
            type,
          }),
        });
        const data = await res.json();
        if (!res.ok) {
          setXtreamCatalogError(data.error || 'تعذر تحميل مكتبة Xtream.');
          return;
        }
        if (type === 'series') {
          setXtreamSeriesList(Array.isArray(data.items) ? data.items : []);
        } else {
          setXtreamMovies(Array.isArray(data.items) ? data.items : []);
        }
      } catch {
        setXtreamCatalogError('تعذر الاتصال بخادم Xtream.');
      } finally {
        setXtreamCatalogLoading(false);
      }
    },
    [xtreamAccount, xtreamSessionPassword]
  );

  const loadXtreamSeriesEpisodes = useCallback(
    async (series: XtreamSeriesPreview) => {
      if (!xtreamAccount || !xtreamSessionPassword) return;
      setSelectedXtreamSeries(series);
      setXtreamCatalogLoading(true);
      setXtreamCatalogError(null);
      try {
        const res = await fetch('/api/xtream/catalog', {
          method: 'POST',
          headers: { 'Content-Type': 'application/json' },
          body: JSON.stringify({
            serverUrl: xtreamAccount.serverUrl,
            username: xtreamAccount.username,
            password: xtreamSessionPassword,
            type: 'series',
            seriesId: series.seriesId,
          }),
        });
        const data = await res.json();
        if (!res.ok) {
          setXtreamCatalogError(data.error || 'تعذر تحميل حلقات المسلسل من Xtream.');
          setXtreamEpisodes([]);
          return;
        }
        setXtreamEpisodes(Array.isArray(data.episodes) ? data.episodes : []);
      } catch {
        setXtreamCatalogError('تعذر الاتصال بخادم Xtream لجلب الحلقات.');
        setXtreamEpisodes([]);
      } finally {
        setXtreamCatalogLoading(false);
      }
    },
    [xtreamAccount, xtreamSessionPassword]
  );

  useEffect(() => {
    if (activeScreen === 'movies' && moviesSourceTab === 'xtream') {
      loadXtreamCatalog(xtreamVodType);
    }
  }, [activeScreen, moviesSourceTab, xtreamVodType, loadXtreamCatalog]);

  const rememberWorkingProvider = useCallback(
    (mediaType: 'movie' | 'tv', tmdbId: number, providerId: string) => {
      if (!tmdbId || !providerId) return;
      const key = `${mediaType}:${tmdbId}`;
      setRememberedProviders((prev) =>
        prev[key] === providerId ? prev : { ...prev, [key]: providerId }
      );
    },
    []
  );

  /**
   * Find & Play + OpenStream Resolution Engine:
   * - Enforces canonical Movie (imdbId/tmdbId) and strict Episode (imdbId:S:E / tmdbId:S:E) IDs.
   * - Uses short-TTL cache + per-provider circuit breaker + remembered working provider boost.
   * - Queries user Stremio addons + OpenStream presets + HosterExtractors + Range Probe via /api/streams/resolve,
   *   plus Xtream VOD matches and verified cloud embed routes (VidLink, Videasy, VidFast, VidRock, VidZee, etc.).
   * - Ranks verified direct streams highest above cloud embed fallbacks. Launches immediately with NO sample fallback.
   */
  const resolveAndPlayTitle = useCallback(
    async (details: MediaDetails, explicitEpisode: EpisodeItem | null) => {
      const targetEpisode =
        details.mediaType === 'tv'
          ? explicitEpisode || (episodes.length > 0 ? episodes[0] : null)
          : null;

      if (details.mediaType === 'tv' && !targetEpisode) {
        setPlaybackFailureNotice({
          title: details.title,
          message: 'يرجى اختيار موسم وحلقة محددة للتشغيل لضمان جلب البث الصحيح للحلقة.',
        });
        return;
      }

      const canonicalIds = buildCanonicalIds({
        mediaType: details.mediaType,
        tmdbId: details.id,
        imdbId: details.imdbId,
        title: details.title,
        seasonNumber: targetEpisode?.seasonNumber,
        episodeNumber: targetEpisode?.episodeNumber,
        episodeTitle: targetEpisode?.name,
      });

      if (canonicalIds.length === 0) {
        setPlaybackFailureNotice({
          title: details.title,
          message: 'لا يتوفر معرف قياسي مطابق (IMDb أو TMDB) لهذا العمل أو الحلقة.',
        });
        return;
      }

      setPlaybackFailureNotice(null);
      setResolvingPlayback(true);
      setResolvingTitle(
        targetEpisode
          ? `${details.title} — م${targetEpisode.seasonNumber} ح${targetEpisode.episodeNumber}`
          : details.title
      );

      const enabledStreamAddons = addons.filter(
        (a) => a.isEnabled && a.resources.some((r) => r.name.toLowerCase() === 'stream')
      );
      const prefResMap: PlaybackPreferences['preferredResolution'] =
        resolutionIdx === 1 ? '4K' : resolutionIdx === 2 ? '1080p' : 'AUTO';
      const rememberedProviderId = rememberedProviders[`${details.mediaType}:${details.id}`];

      const cacheKey = [
        details.mediaType,
        details.id || details.imdbId || '',
        targetEpisode ? `${targetEpisode.seasonNumber}x${targetEpisode.episodeNumber}` : 'movie',
      ].join('|');
      const cacheFingerprint = [
        'v2',
        String(openStreamEnabled),
        String(resolutionIdx),
        enabledStreamAddons.map((a) => a.addonUrl).sort().join(','),
      ].join('|');

      let rankedSources: RankedStreamSource[] =
        (streamCacheRef.current.get(cacheKey, cacheFingerprint) as
          | RankedStreamSource[]
          | null) || [];

      if (rankedSources.length === 0) {
        const candidates: RawStreamCandidate[] = [];

        // 1. Authorized Xtream VOD matches (if signed in)
        if (details.mediaType === 'movie' && xtreamAccount?.isEnabled && xtreamMovies.length > 0) {
          const normTitle = details.title.trim().toLowerCase();
          const matchingVod = xtreamMovies.filter((m) =>
            m.name.trim().toLowerCase().includes(normTitle)
          );
          for (const m of matchingVod) {
            candidates.push({
              providerId: 'xtream_vod',
              providerName: 'Xtream VOD',
              providerKind: 'xtream',
              url: m.streamUrl,
              title: m.name,
              container: m.containerExtension,
              reliabilityScore: 30,
              isVerifiedPlayable: true,
            });
          }
        }

        // 2. Unified server-side OpenStream + Stremio addon resolution + Range Probe
        try {
          const blockedProviders = [
            ...enabledStreamAddons
              .map((a) => a.name)
              .filter((id) => circuitBreakerRef.current.isOpen(id)),
            ...OPENSTREAM_WEB_ROUTES.map((r) => `openstream_${r.id}`).filter((id) =>
              circuitBreakerRef.current.isOpen(id)
            ),
          ];
          const resp = await fetch('/api/streams/resolve', {
            method: 'POST',
            headers: { 'Content-Type': 'application/json' },
            body: JSON.stringify({
              mediaType: details.mediaType,
              tmdbId: details.id > 0 ? details.id : undefined,
              imdbId: details.imdbId || undefined,
              title: details.title,
              seasonNumber: targetEpisode?.seasonNumber,
              episodeNumber: targetEpisode?.episodeNumber,
              candidateIds: canonicalIds,
              addons: enabledStreamAddons.map((a) => ({
                id: a.id || a.addonUrl,
                name: a.name,
                addonUrl: a.addonUrl,
              })),
              includeOpenStreamPresets: openStreamEnabled,
              includeWebRoutes: openStreamEnabled,
              blockedProviders,
            }),
          });
          if (resp.ok) {
            const json = await resp.json();
            const list = Array.isArray(json.candidates) ? json.candidates : [];
            for (const c of list) {
              if (c && typeof c.url === 'string') {
                candidates.push(c as RawStreamCandidate);
              }
            }
            const errors = Array.isArray(json.providerErrors) ? json.providerErrors : [];
            for (const err of errors) {
              if (err && typeof err.providerId === 'string') {
                circuitBreakerRef.current.recordFailure(err.providerId);
              }
            }
          }
        } catch {
          // Continue with any local Xtream candidates already collected
        }

        const browserCaps = detectBrowserPlaybackCapabilities();
        rankedSources = rankStreamSources(candidates, {
          preferredResolution: prefResMap,
          prefer4k: resolutionIdx !== 2 && browserCaps.supports4k,
          ...browserCaps,
          preferHdr: false,
          rememberedProviderId,
        });

        if (rankedSources.length > 0) {
          streamCacheRef.current.set(cacheKey, cacheFingerprint, rankedSources);
        }
      }

      setResolvingPlayback(false);

      if (rankedSources.length === 0) {
        const noAddonsHint =
          !openStreamEnabled && enabledStreamAddons.length === 0
            ? 'محرك OpenStream التلقائي معطّل ولا توجد إضافات Stremio مفعّلة. فعّل OpenStream أو أضف إضافة متوافقة من الإعدادات.'
            : 'لم تعثر المصادر المتصلة على بث متوافق لهذا العمل أو لهذه الحلقة تحديداً.';
        setPlaybackFailureNotice({
          title: details.title,
          message: noAddonsHint,
        });
        return;
      }

      const best = rankedSources[0];
      const mediaKey = targetEpisode
        ? `tv_${details.id || details.imdbId}_s${targetEpisode.seasonNumber}_e${targetEpisode.episodeNumber}`
        : `${details.mediaType}_${details.id || details.imdbId}`;
      const subtitleLabel = targetEpisode
        ? `الموسم ${targetEpisode.seasonNumber} · الحلقة ${targetEpisode.episodeNumber} · ${targetEpisode.name}`
        : [details.mediaType === 'movie' ? 'فيلم' : 'مسلسل', details.releaseYear]
            .filter(Boolean)
            .join(' · ');
      const saved = watchProgressList.find((w) => w.mediaKey === mediaKey);

      rememberWorkingProvider(details.mediaType, details.id, best.providerId);
      circuitBreakerRef.current.recordSuccess(best.providerId);

      setActivePlayerRequest({
        mediaKey,
        tmdbId: details.id,
        mediaType: details.mediaType,
        title: details.title,
        subtitleLabel,
        posterUrl: details.posterUrl,
        backdropUrl: details.backdropUrl,
        streamUrl: best.url,
        initialPositionSec: saved?.positionSec ?? 0,
        customUserAgent: best.headers?.['User-Agent'],
        customHeaderToken: best.headerToken ?? null,
        subtitles: best.subtitles,
        rankedSources,
        activeQualityBadge: best.qualityBadge,
        isEmbed: false,
      });
      setLastRemoteAction(`تشغيل تلقائي (${best.qualityBadge}) ← ${details.title}`);
    },
    [
      addons,
      episodes,
      openStreamEnabled,
      rememberWorkingProvider,
      rememberedProviders,
      resolutionIdx,
      watchProgressList,
      xtreamAccount?.isEnabled,
      xtreamMovies,
    ]
  );

  const navigateToScreen = useCallback((dest: DestinationId, enterContent = true) => {
    const idx = NAV_ITEMS.findIndex((item) => item.id === dest);
    setActiveDetailTarget(null);
    setActiveScreen(dest);
    if (idx >= 0) setRailIndex(idx);
    setFocusZone(enterContent ? 'content' : 'rail');
  }, []);

  const handleDpad = useCallback(
    (direction: 'up' | 'down' | 'left' | 'right' | 'center' | 'back') => {
      if (activePlayerRequest) {
        setPlayerRemoteSignal((prev) => ({ action: direction, tick: (prev?.tick || 0) + 1 }));
        setLastRemoteAction(`المشغل ← ${direction}`);
        return;
      }

      if (playbackFailureNotice || addonSeriesPromptItem) {
        if (direction === 'back') {
          setPlaybackFailureNotice(null);
          setAddonSeriesPromptItem(null);
        }
        return;
      }

      if (focusZone === 'detail') {
        if (direction === 'back') {
          setActiveDetailTarget(null);
          setFocusZone('content');
          setLastRemoteAction('رجوع ← إغلاق التفاصيل');
        }
        return;
      }

      if (focusZone === 'exit_dialog') {
        if (direction === 'back' || direction === 'center') {
          setFocusZone('rail');
          setLastRemoteAction('إلغاء الخروج');
        }
        return;
      }

      if (direction === 'back') {
        if (focusZone === 'content') {
          const idx = NAV_ITEMS.findIndex((i) => i.id === activeScreen);
          if (idx >= 0) setRailIndex(idx);
          setFocusZone('rail');
          setLastRemoteAction('رجوع ← القائمة الجانبية');
        } else if (activeScreen !== 'home') {
          navigateToScreen('home', false);
          setLastRemoteAction('رجوع ← الرئيسية');
        } else {
          setFocusZone('exit_dialog');
          setLastRemoteAction('رجوع ← تأكيد الخروج');
        }
        return;
      }

      if (focusZone === 'rail') {
        if (direction === 'up') {
          const next = Math.max(0, railIndex - 1);
          setRailIndex(next);
          setLastRemoteAction(`القائمة ↑ ${NAV_ITEMS[next].label}`);
        } else if (direction === 'down') {
          const next = Math.min(NAV_ITEMS.length - 1, railIndex + 1);
          setRailIndex(next);
          setLastRemoteAction(`القائمة ↓ ${NAV_ITEMS[next].label}`);
        } else if (direction === 'left' || direction === 'center') {
          const dest = NAV_ITEMS[railIndex].id;
          navigateToScreen(dest, true);
          setLastRemoteAction(`فتح ← ${NAV_ITEMS[railIndex].label}`);
        }
        return;
      }

      if (direction === 'right') {
        const idx = NAV_ITEMS.findIndex((i) => i.id === activeScreen);
        if (idx >= 0) setRailIndex(idx);
        setFocusZone('rail');
        setLastRemoteAction('يمين ← القائمة الجانبية');
      }
    },
    [
      activePlayerRequest,
      activeScreen,
      addonSeriesPromptItem,
      focusZone,
      navigateToScreen,
      playbackFailureNotice,
      railIndex,
    ]
  );

  useEffect(() => {
    const onKeyDown = (e: KeyboardEvent) => {
      const target = e.target as HTMLElement | null;
      if (target && (target.tagName === 'INPUT' || target.tagName === 'TEXTAREA')) return;

      if (e.key === 'ArrowUp') {
        e.preventDefault();
        handleDpad('up');
      } else if (e.key === 'ArrowDown') {
        e.preventDefault();
        handleDpad('down');
      } else if (e.key === 'ArrowLeft') {
        e.preventDefault();
        handleDpad('left');
      } else if (e.key === 'ArrowRight') {
        e.preventDefault();
        handleDpad('right');
      } else if (e.key === 'Enter') {
        e.preventDefault();
        handleDpad('center');
      } else if (e.key === 'Escape') {
        e.preventDefault();
        handleDpad('back');
      }
    };
    window.addEventListener('keydown', onKeyDown);
    return () => window.removeEventListener('keydown', onKeyDown);
  }, [handleDpad]);

  const railExpanded = focusZone === 'rail';
  const motionClass = reducedMotion ? '' : 'transition-all duration-150 ease-out';

  const renderPosterGrid = (items: MediaItem[]) => (
    <div className="grid grid-cols-2 sm:grid-cols-4 lg:grid-cols-5 gap-3.5">
      {items.map((item) => (
        <button
          key={item.mediaKey}
          type="button"
          onClick={() => openDetails(item)}
          className={`group relative aspect-[2/3] rounded-xl overflow-hidden bg-[#101329] border border-[#282D54] hover:border-[#A682FF] focus-visible:border-[#A682FF] focus-visible:ring-2 focus-visible:ring-[#A682FF] text-right ${motionClass} hover:scale-[1.03]`}
        >
          {item.posterUrl ? (
            <img
              src={item.posterUrl}
              alt={item.title}
              referrerPolicy="no-referrer"
              className="w-full h-full object-cover"
            />
          ) : (
            <div className="w-full h-full flex items-center justify-center bg-[#171B38]">
              <Film className="w-8 h-8 text-[#707091]" />
            </div>
          )}
          <div className="absolute inset-x-0 bottom-0 h-2/3 bg-gradient-to-t from-[#07070D] via-[#07070D]/90 via-45% to-transparent" />
          <div className="absolute bottom-0 inset-x-0 p-3 pb-3.5">
            <div className="text-xs font-semibold text-[#F4F3FA] leading-snug line-clamp-2 drop-shadow-sm">{item.title}</div>
            <div className="text-[11px] text-[#C8C7E2] mt-1 tabular-nums">
              {[
                item.mediaType === 'movie' ? 'فيلم' : 'مسلسل',
                item.releaseYear,
                item.voteAverage > 0 ? `★ ${item.voteAverage.toFixed(1)}` : null,
              ]
                .filter(Boolean)
                .join(' · ')}
            </div>
          </div>
        </button>
      ))}
    </div>
  );

  const renderMissingCredentials = () => (
    <div className="rounded-2xl bg-[#101329] border border-[#282D54] p-7 flex flex-col gap-3">
      <div className="w-10 h-10 rounded-xl bg-[#171B38] border border-[#282D54] flex items-center justify-center text-[#A682FF]">
        <KeyRound className="w-5 h-5" />
      </div>
      <span className="text-xs font-semibold text-[#A682FF]">تنبيه مزود البيانات</span>
      <h3 className="font-display text-xl font-semibold text-[#F4F3FA]">
        مكتبة الأفلام والمسلسلات بانتظار التفعيل
      </h3>
      <p className="text-xs text-[#A5A4C2] max-w-xl leading-relaxed">
        لا يزال بإمكانك مشاهدة القنوات العربية والعالمية في البث المباشر أو تصفح إضافاتك وحساب Xtream من قسم الأفلام والإعدادات.
      </p>
      <div className="flex flex-wrap items-center gap-3 pt-2">
        <button
          type="button"
          onClick={() => navigateToScreen('live_tv', true)}
          className="px-4 py-2 rounded-xl text-xs font-semibold bg-[#7541D8] text-[#F4F3FA] hover:bg-[#8655E3]"
        >
          مشاهدة البث المباشر
        </button>
        <button
          type="button"
          onClick={() => navigateToScreen('settings', true)}
          className="px-4 py-2 rounded-xl text-xs font-semibold bg-[#171B38] text-[#F4F3FA] border border-[#282D54] hover:border-[#A682FF]"
        >
          إدارة الإضافات والإعدادات
        </button>
        <button
          type="button"
          onClick={loadHome}
          className="px-4 py-2 rounded-xl text-xs font-semibold bg-[#171B38] text-[#A5A4C2] border border-[#282D54] hover:border-[#A682FF]"
        >
          إعادة المحاولة
        </button>
      </div>
    </div>
  );

  return (
    <div dir="rtl" className="grid grid-cols-1 xl:grid-cols-[1fr_270px] gap-6 items-start">
      {/* Android TV Screen Frame */}
      <div className="relative w-full min-h-[600px] xl:h-[calc(100vh-3rem)] max-h-[850px] rounded-2xl overflow-hidden bg-[#07070D] border border-[#282D54] shadow-2xl flex select-none">
        {!activeDetailTarget && (
          <aside
            className={`h-full bg-[#0B0C1A] border-l border-[#1F2342] flex flex-col justify-between py-6 px-3 shrink-0 z-20 ${motionClass} ${
              railExpanded ? 'w-56' : 'w-16'
            }`}
          >
            <div className={`flex items-center ${railExpanded ? 'px-2.5' : 'justify-center'}`}>
              <NovaLogo compact={!railExpanded} />
            </div>

            <nav className="flex flex-col gap-1.5" aria-label="قائمة التنقل الرئيسية">
              {NAV_ITEMS.map((item, idx) => {
                const IconComp = item.icon;
                const isSelected = activeScreen === item.id;
                const isFocused = focusZone === 'rail' && railIndex === idx;
                return (
                  <button
                    key={item.id}
                    type="button"
                    aria-label={item.label}
                    title={item.label}
                    onClick={() => {
                      setRailIndex(idx);
                      navigateToScreen(item.id, true);
                      setLastRemoteAction(`تم اختيار ← ${item.label}`);
                    }}
                    className={`flex items-center gap-3 rounded-xl px-3 py-2.5 text-sm font-medium whitespace-nowrap ${motionClass} ${
                      railExpanded ? 'justify-start' : 'justify-center'
                    } ${
                      isFocused
                        ? 'bg-[#7541D8] text-white ring-2 ring-[#F4F3FA] scale-[1.03]'
                        : isSelected
                          ? 'bg-[#171B38] text-[#D8CAFF]'
                          : 'text-[#A5A4C2] hover:bg-[#101329] hover:text-[#F4F3FA]'
                    }`}
                  >
                    <IconComp className="w-4 h-4 shrink-0" />
                    {railExpanded && <span>{item.label}</span>}
                  </button>
                );
              })}
            </nav>

            <div className={`text-[11px] text-[#707091] ${railExpanded ? 'px-2.5' : 'text-center'}`}>
              {railExpanded ? 'اضغط يسار للدخول' : 'TV'}
            </div>
          </aside>
        )}

        <main className="flex-1 h-full overflow-y-auto bg-[#07070D]">
          {activeDetailTarget ? (
            <div className="min-h-full">
              {detailLoading ? (
                <div className="p-10 text-sm text-[#A5A4C2]">جارٍ تحميل تفاصيل العمل...</div>
              ) : detailError ? (
                <div className="p-8">
                  <div className="rounded-2xl bg-[#101329] border border-[#282D54] p-6 flex items-center justify-between">
                    <div className="text-sm text-[#A5A4C2]">{detailError}</div>
                    <button
                      type="button"
                      onClick={() => {
                        setActiveDetailTarget(null);
                        setFocusZone('content');
                      }}
                      className="px-4 py-2 rounded-xl bg-[#7541D8] text-xs font-semibold text-white"
                    >
                      رجوع
                    </button>
                  </div>
                </div>
              ) : detailData ? (
                <div className="flex flex-col gap-7 pb-10">
                  {/* Backdrop + Poster Hero */}
                  <div className="relative min-h-[300px] flex items-end">
                    {detailData.backdropUrl && (
                      <img
                        src={detailData.backdropUrl}
                        alt={detailData.title}
                        referrerPolicy="no-referrer"
                        className="absolute inset-0 w-full h-full object-cover opacity-50"
                      />
                    )}
                    <div className="absolute inset-0 bg-gradient-to-t from-[#07070D] via-[#07070D]/80 to-[#07070D]/40" />

                    <div className="relative z-10 w-full p-8 flex items-end gap-6">
                      <div className="w-36 aspect-[2/3] rounded-xl overflow-hidden bg-[#101329] border border-[#282D54] shrink-0">
                        {detailData.posterUrl ? (
                          <img
                            src={detailData.posterUrl}
                            alt={detailData.title}
                            referrerPolicy="no-referrer"
                            className="w-full h-full object-cover"
                          />
                        ) : (
                          <div className="w-full h-full flex items-center justify-center">
                            <Film className="w-8 h-8 text-[#707091]" />
                          </div>
                        )}
                      </div>

                      <div className="flex-1 flex flex-col gap-2.5">
                        <div className="text-xs font-semibold text-[#A682FF] tabular-nums">
                          {[
                            detailData.mediaType === 'movie' ? 'فيلم' : 'مسلسل',
                            detailData.releaseYear,
                            detailData.runtimeLabel,
                            detailData.voteAverage > 0 ? `★ ${detailData.voteAverage.toFixed(1)}` : null,
                          ]
                            .filter(Boolean)
                            .join(' · ')}
                        </div>
                        <h2 className="font-display text-2xl sm:text-3xl font-semibold text-[#F4F3FA]">
                          {detailData.title}
                        </h2>
                        {detailData.genres.length > 0 && (
                          <div className="text-xs text-[#D8CAFF]">
                            {detailData.genres.map((g) => g.name).join(' · ')}
                          </div>
                        )}
                        <p className="text-xs text-[#A5A4C2] max-w-2xl leading-relaxed line-clamp-3">
                          {detailData.overview || 'لا يتوفر وصف متاح لهذا العمل.'}
                        </p>
                        <div className="flex items-center gap-3 pt-1">
                          <button
                            type="button"
                            onClick={() => resolveAndPlayTitle(detailData, null)}
                            className="inline-flex items-center gap-2 px-5 py-2.5 rounded-xl bg-[#7541D8] hover:bg-[#8655E3] text-xs font-semibold text-white"
                          >
                            <Play className="w-3.5 h-3.5" />
                            {detailData.mediaType === 'tv' ? 'تشغيل الحلقة الأولى' : 'تشغيل الآن'}
                          </button>
                          <button
                            type="button"
                            onClick={() => toggleFavorite(detailData)}
                            className="inline-flex items-center gap-2 px-4 py-2.5 rounded-xl bg-[#171B38] border border-[#282D54] hover:border-[#A682FF] text-xs font-semibold text-[#F4F3FA]"
                          >
                            <Bookmark className="w-3.5 h-3.5" />
                            {favorites.some((f) => f.mediaKey === detailData.mediaKey)
                              ? 'في قائمتي'
                              : 'إضافة إلى قائمتي'}
                          </button>
                          <button
                            type="button"
                            onClick={() => {
                              setActiveDetailTarget(null);
                              setFocusZone('content');
                            }}
                            className="inline-flex items-center gap-2 px-4 py-2.5 rounded-xl bg-[#101329] border border-[#282D54] hover:border-[#A682FF] text-xs font-semibold text-[#A5A4C2]"
                          >
                            رجوع
                          </button>
                        </div>
                      </div>
                    </div>
                  </div>

                  {/* Cast */}
                  {detailData.cast.length > 0 && (
                    <section className="px-8 flex flex-col gap-3">
                      <h3 className="font-display text-base font-semibold text-[#F4F3FA]">طاقم التمثيل</h3>
                      <div className="grid grid-cols-3 sm:grid-cols-6 gap-3">
                        {detailData.cast.slice(0, 6).map((member) => (
                          <div
                            key={member.id}
                            className="rounded-xl bg-[#101329] border border-[#282D54] overflow-hidden"
                          >
                            <div className="aspect-[4/5] bg-[#0B0C1A]">
                              {member.profileUrl && (
                                <img
                                  src={member.profileUrl}
                                  alt={member.name}
                                  referrerPolicy="no-referrer"
                                  className="w-full h-full object-cover"
                                />
                              )}
                            </div>
                            <div className="p-2.5">
                              <div className="text-[11px] font-semibold text-[#F4F3FA] truncate">
                                {member.name}
                              </div>
                              <div className="text-[10px] text-[#A5A4C2] truncate">
                                {member.character}
                              </div>
                            </div>
                          </div>
                        ))}
                      </div>
                    </section>
                  )}

                  {/* Seasons & Episodes */}
                  {detailData.seasons.length > 0 && (
                    <section className="px-8 flex flex-col gap-3">
                      <h3 className="font-display text-base font-semibold text-[#F4F3FA]">
                        المواسم والحلقات
                      </h3>
                      <div className="flex flex-wrap gap-2">
                        {detailData.seasons.map((season) => (
                          <button
                            key={season.seasonNumber}
                            type="button"
                            onClick={() => loadSeasonEpisodes(detailData.id, season.seasonNumber)}
                            className={`px-3 py-1.5 rounded-lg text-xs font-medium border ${
                              selectedSeason === season.seasonNumber
                                ? 'bg-[#7541D8] text-white border-[#A682FF]'
                                : 'bg-[#101329] text-[#A5A4C2] border-[#282D54]'
                            }`}
                          >
                            {season.name}
                          </button>
                        ))}
                      </div>

                      {episodesLoading ? (
                        <div className="text-xs text-[#A5A4C2]">جارٍ تحميل الحلقات...</div>
                      ) : (
                        <div className="flex flex-col gap-2.5">
                          {episodes.map((ep) => (
                            <button
                              key={ep.id}
                              type="button"
                              onClick={() => resolveAndPlayTitle(detailData, ep)}
                              className="w-full rounded-xl bg-[#101329] border border-[#282D54] hover:border-[#A682FF] p-3 flex items-center gap-4 text-right"
                            >
                              <div className="w-28 aspect-video rounded-lg bg-[#0B0C1A] overflow-hidden shrink-0">
                                {ep.stillUrl && (
                                  <img
                                    src={ep.stillUrl}
                                    alt={ep.name}
                                    referrerPolicy="no-referrer"
                                    className="w-full h-full object-cover"
                                  />
                                )}
                              </div>
                              <div className="flex-1 min-w-0">
                                <div className="text-[10px] font-semibold text-[#A682FF] tabular-nums">
                                  الحلقة {ep.episodeNumber}
                                  {ep.runtimeMinutes ? ` · ${ep.runtimeMinutes} د` : ''}
                                  {ep.airDate ? ` · ${ep.airDate}` : ''}
                                </div>
                                <div className="text-xs font-semibold text-[#F4F3FA] truncate mt-0.5">
                                  {ep.name}
                                </div>
                                <div className="text-[11px] text-[#A5A4C2] line-clamp-1 mt-0.5">
                                  {ep.overview}
                                </div>
                              </div>
                              <Play className="w-4 h-4 text-[#A682FF] shrink-0" />
                            </button>
                          ))}
                        </div>
                      )}
                    </section>
                  )}
                </div>
              ) : null}
            </div>
          ) : (
            <div className="px-8 py-6 flex flex-col gap-6">
              {activeScreen === 'home' && (
                <>
                  <div className="flex items-center justify-between">
                    <NovaLogo />
                    <span className="text-xs font-medium text-[#A5A4C2]">الأفلام والمسلسلات والبث المباشر</span>
                  </div>

                  {watchProgressList.length > 0 && (
                    <section className="flex flex-col gap-3">
                      <div>
                        <h3 className="font-display text-sm font-semibold text-[#F4F3FA]">
                          متابعة المشاهدة
                        </h3>
                        <p className="text-[11px] text-[#A5A4C2]">
                          استكمال التشغيل من آخر موضع توقفت عنده
                        </p>
                      </div>
                      <div className="grid grid-cols-1 sm:grid-cols-3 gap-3">
                        {watchProgressList.slice(0, 6).map((item) => {
                          const pct =
                            item.durationSec > 0
                              ? Math.min(100, Math.max(2, (item.positionSec / item.durationSec) * 100))
                              : 15;
                          return (
                            <button
                              key={item.mediaKey}
                              type="button"
                              onClick={() =>
                                setActivePlayerRequest({
                                  mediaKey: item.mediaKey,
                                  tmdbId: item.tmdbId,
                                  mediaType: item.mediaType,
                                  title: item.title,
                                  subtitleLabel: item.subtitleLabel,
                                  posterUrl: item.posterUrl,
                                  backdropUrl: item.backdropUrl,
                                  streamUrl: item.streamUrl,
                                  initialPositionSec: item.positionSec,
                                })
                              }
                              className="relative aspect-video rounded-xl overflow-hidden bg-[#101329] border border-[#282D54] hover:border-[#A682FF] text-right group"
                            >
                              {(item.backdropUrl || item.posterUrl) && (
                                <img
                                  src={item.backdropUrl || item.posterUrl || ''}
                                  alt={item.title}
                                  referrerPolicy="no-referrer"
                                  className="w-full h-full object-cover opacity-70"
                                />
                              )}
                              <div className="absolute inset-0 bg-gradient-to-t from-[#07070D]/95 via-[#07070D]/40 to-transparent" />
                              <div className="absolute bottom-0 inset-x-0 p-3 flex flex-col gap-1">
                                <div className="text-xs font-semibold text-[#F4F3FA] truncate">
                                  {item.title}
                                </div>
                                <div className="text-[10px] text-[#D8CAFF] truncate tabular-nums">
                                  {[item.subtitleLabel, `استكمال ${formatSecDuration(item.positionSec)}`]
                                    .filter(Boolean)
                                    .join(' · ')}
                                </div>
                                <div className="w-full h-1 rounded-full bg-[#171B38] overflow-hidden mt-0.5">
                                  <div
                                    style={{ width: `${pct}%` }}
                                    className="h-full bg-[#7541D8] rounded-full"
                                  />
                                </div>
                              </div>
                            </button>
                          );
                        })}
                      </div>
                    </section>
                  )}

                  {homeLoading ? (
                    <div className="rounded-2xl bg-[#101329] border border-[#282D54] p-8 text-sm text-[#A5A4C2]">
                      جارٍ تحميل أحدث الأفلام والمسلسلات...
                    </div>
                  ) : !tmdbConfigured ? (
                    renderMissingCredentials()
                  ) : homeError ? (
                    <div className="rounded-2xl bg-[#101329] border border-[#282D54] p-6 flex items-center justify-between">
                      <div className="flex items-center gap-3 text-xs text-[#A5A4C2]">
                        <WifiOff className="w-4 h-4 text-[#A682FF]" />
                        {homeError}
                      </div>
                      <button
                        type="button"
                        onClick={loadHome}
                        className="inline-flex items-center gap-1.5 px-3.5 py-2 rounded-lg bg-[#7541D8] text-xs font-semibold text-white"
                      >
                        <RefreshCw className="w-3.5 h-3.5" />
                        إعادة المحاولة
                      </button>
                    </div>
                  ) : (
                    <>
                      {featuredMovie && (
                        <section className="relative rounded-2xl overflow-hidden border border-[#282D54] bg-[#101329] min-h-[220px] flex items-center">
                          {featuredMovie.backdropUrl && (
                            <img
                              src={featuredMovie.backdropUrl}
                              alt={featuredMovie.title}
                              referrerPolicy="no-referrer"
                              className="absolute inset-0 w-full h-full object-cover opacity-55"
                            />
                          )}
                          <div className="absolute inset-0 bg-gradient-to-l from-[#07070D]/95 via-[#0E1022]/85 to-transparent" />
                          <div className="relative z-10 p-7 max-w-xl flex flex-col gap-2.5">
                            <span className="text-xs font-semibold text-[#A682FF] tabular-nums">
                              {[
                                'العمل المميز',
                                featuredMovie.releaseYear,
                                featuredMovie.voteAverage > 0
                                  ? `★ ${featuredMovie.voteAverage.toFixed(1)}`
                                  : null,
                              ]
                                .filter(Boolean)
                                .join(' · ')}
                            </span>
                            <h2 className="font-display text-2xl sm:text-3xl font-semibold text-[#F4F3FA] leading-tight">
                              {featuredMovie.title}
                            </h2>
                            <p className="text-xs text-[#A5A4C2] line-clamp-3 leading-relaxed">
                              {featuredMovie.overview}
                            </p>
                            <div className="flex items-center gap-3 pt-1">
                              <button
                                type="button"
                                onClick={() => openDetails(featuredMovie)}
                                className="inline-flex items-center gap-2 px-4 py-2 rounded-xl bg-[#7541D8] hover:bg-[#8655E3] text-xs font-semibold text-white"
                              >
                                <Info className="w-3.5 h-3.5" />
                                عرض التفاصيل والتشغيل
                              </button>
                              <button
                                type="button"
                                onClick={() => toggleFavorite(featuredMovie)}
                                className="inline-flex items-center gap-2 px-4 py-2 rounded-xl bg-[#171B38] border border-[#282D54] hover:border-[#A682FF] text-xs font-semibold text-[#F4F3FA]"
                              >
                                <Bookmark className="w-3.5 h-3.5" />
                                {favorites.some((f) => f.mediaKey === featuredMovie.mediaKey)
                                  ? 'في قائمتي'
                                  : 'إضافة لقائمتي'}
                              </button>
                            </div>
                          </div>
                        </section>
                      )}

                      {trendingMovies.length > 0 && (
                        <section className="flex flex-col gap-3">
                          <h3 className="font-display text-sm font-semibold text-[#F4F3FA]">
                            الأفلام الرائجة
                          </h3>
                          {renderPosterGrid(trendingMovies.slice(0, 5))}
                        </section>
                      )}

                      {popularSeries.length > 0 && (
                        <section className="flex flex-col gap-3">
                          <h3 className="font-display text-sm font-semibold text-[#F4F3FA]">
                            أشهر المسلسلات
                          </h3>
                          {renderPosterGrid(popularSeries.slice(0, 5))}
                        </section>
                      )}

                      {recommendedCategories.length > 0 && (
                        <section className="flex flex-col gap-3">
                          <h3 className="font-display text-sm font-semibold text-[#F4F3FA]">
                            تصنيفات مقترحة
                          </h3>
                          <div className="flex flex-wrap gap-2">
                            {recommendedCategories.map((genre) => (
                              <button
                                key={genre.id}
                                type="button"
                                onClick={() => {
                                  setCatalogType('movie');
                                  setSelectedGenre(genre);
                                  navigateToScreen('movies', true);
                                }}
                                className="px-4 py-2 rounded-xl bg-[#101329] border border-[#282D54] hover:border-[#A682FF] hover:bg-[#171B38] text-xs font-medium text-[#F4F3FA]"
                              >
                                {genre.name}
                              </button>
                            ))}
                          </div>
                        </section>
                      )}
                    </>
                  )}

                  {recentlyViewed.length > 0 && (
                    <section className="flex flex-col gap-3">
                      <h3 className="font-display text-sm font-semibold text-[#F4F3FA]">
                        شوهد مؤخراً
                      </h3>
                      {renderPosterGrid(recentlyViewed.slice(0, 5))}
                    </section>
                  )}
                </>
              )}

              {activeScreen === 'search' && (
                <div className="flex flex-col gap-5">
                  <div>
                    <h2 className="font-display text-2xl font-semibold text-[#F4F3FA]">البحث</h2>
                    <p className="text-xs text-[#A5A4C2]">ابحث عن الأفلام والمسلسلات في المكتبة</p>
                  </div>

                  <form
                    onSubmit={(e) => {
                      e.preventDefault();
                      executeSearch(searchQuery);
                    }}
                    className="flex items-center gap-3"
                  >
                    <div className="flex-1 flex items-center gap-2.5 px-4 py-2.5 rounded-xl bg-[#101329] border border-[#282D54] focus-within:border-[#A682FF]">
                      <Search className="w-4 h-4 text-[#707091]" />
                      <input
                        type="text"
                        value={searchQuery}
                        onChange={(e) => setSearchQuery(e.target.value)}
                        placeholder="اكتب اسم الفيلم أو المسلسل..."
                        className="w-full bg-transparent text-xs text-[#F4F3FA] placeholder-[#707091] focus:outline-none"
                      />
                    </div>
                    <button
                      type="submit"
                      className="px-4 py-2.5 rounded-xl bg-[#7541D8] hover:bg-[#8655E3] text-xs font-semibold text-white"
                    >
                      بحث
                    </button>
                  </form>

                  {searchLoading ? (
                    <div className="text-xs text-[#A5A4C2]">جارٍ البحث...</div>
                  ) : !tmdbConfigured ? (
                    renderMissingCredentials()
                  ) : searchError ? (
                    <div className="text-xs text-[#A5A4C2]">{searchError}</div>
                  ) : !hasSearched ? (
                    <div className="rounded-2xl bg-[#101329] border border-[#282D54] p-7 text-xs text-[#A5A4C2]">
                      أدخل اسم الفيلم أو المسلسل في الحقل أعلاه واضغط على بحث.
                    </div>
                  ) : searchResults.length === 0 ? (
                    <div className="rounded-2xl bg-[#101329] border border-[#282D54] p-7 text-xs text-[#A5A4C2]">
                      لا توجد نتائج مطابقة للبحث &ldquo;{searchQuery}&rdquo;.
                    </div>
                  ) : (
                    renderPosterGrid(searchResults)
                  )}
                </div>
              )}

              {activeScreen === 'live_tv' && (
                <LiveTvPreview
                  currentlyPlayingChannelKey={currentlyPlayingChannelKey}
                  onPlayChannel={(req) => {
                    setCurrentlyPlayingChannelKey(req.liveChannelKey || null);
                    setActivePlayerRequest(req);
                    setLastRemoteAction(`البث المباشر ← ${req.title}`);
                  }}
                />
              )}

              {activeScreen === 'movies' && (
                <div className="flex flex-col gap-5">
                  <div className="flex flex-wrap items-center justify-between gap-3">
                    <div>
                      <h2 className="font-display text-2xl font-semibold text-[#F4F3FA]">
                        {moviesSourceTab === 'addons'
                          ? 'مكتبة إضافات Stremio'
                          : moviesSourceTab === 'xtream'
                            ? 'أفلام ومسلسلات Xtream'
                            : catalogType === 'movie'
                              ? 'الأفلام'
                              : 'المسلسلات'}
                      </h2>
                      <p className="text-xs text-[#A5A4C2]">
                        {moviesSourceTab === 'addons'
                          ? 'تصفح الأفلام والمسلسلات من الإضافات المفعّلة'
                          : moviesSourceTab === 'xtream'
                            ? 'محتوى الفيديو حسب الطلب من حساب Xtream الخاص بك'
                            : selectedGenre
                              ? `تصفية حسب: ${selectedGenre.name}`
                              : 'تصفح أحدث الإصدارات والتصنيفات العالمية والعربية'}
                      </p>
                    </div>

                    <div className="flex items-center gap-2">
                      {(
                        [
                          { id: 'tmdb', label: 'المكتبة الشاملة' },
                          { id: 'addons', label: 'إضافات Stremio' },
                          { id: 'xtream', label: 'مكتبة Xtream' },
                        ] as const
                      ).map((tab) => (
                        <button
                          key={tab.id}
                          type="button"
                          onClick={() => setMoviesSourceTab(tab.id)}
                          className={`px-3 py-1.5 rounded-lg text-xs font-semibold border ${
                            moviesSourceTab === tab.id
                              ? 'bg-[#7541D8] text-white border-[#A682FF]'
                              : 'bg-[#101329] text-[#A5A4C2] border-[#282D54]'
                          }`}
                        >
                          {tab.label}
                        </button>
                      ))}
                    </div>
                  </div>

                  {moviesSourceTab === 'tmdb' && (
                    <>
                      <div className="flex items-center gap-2.5">
                        <button
                          type="button"
                          onClick={() => {
                            setCatalogType('movie');
                            setSelectedGenre(null);
                          }}
                          className={`px-4 py-2 rounded-lg text-xs font-semibold border ${
                            catalogType === 'movie'
                              ? 'bg-[#7541D8] text-white border-[#A682FF]'
                              : 'bg-[#101329] text-[#A5A4C2] border-[#282D54]'
                          }`}
                        >
                          أفلام شائعة
                        </button>
                        <button
                          type="button"
                          onClick={() => {
                            setCatalogType('tv');
                            setSelectedGenre(null);
                          }}
                          className={`px-4 py-2 rounded-lg text-xs font-semibold border ${
                            catalogType === 'tv'
                              ? 'bg-[#7541D8] text-white border-[#A682FF]'
                              : 'bg-[#101329] text-[#A5A4C2] border-[#282D54]'
                          }`}
                        >
                          مسلسلات شائعة
                        </button>
                      </div>

                      {catalogGenres.length > 0 && (
                        <div className="flex flex-wrap gap-2">
                          <button
                            type="button"
                            onClick={() => setSelectedGenre(null)}
                            className={`px-3 py-1.5 rounded-lg text-[11px] font-medium border ${
                              selectedGenre === null
                                ? 'bg-[#7541D8] text-white border-[#A682FF]'
                                : 'bg-[#101329] text-[#A5A4C2] border-[#282D54]'
                            }`}
                          >
                            كل التصنيفات
                          </button>
                          {catalogGenres.map((genre) => (
                            <button
                              key={genre.id}
                              type="button"
                              onClick={() => setSelectedGenre(genre)}
                              className={`px-3 py-1.5 rounded-lg text-[11px] font-medium border ${
                                selectedGenre?.id === genre.id
                                  ? 'bg-[#7541D8] text-white border-[#A682FF]'
                                  : 'bg-[#101329] text-[#A5A4C2] border-[#282D54]'
                              }`}
                            >
                              {genre.name}
                            </button>
                          ))}
                        </div>
                      )}

                      {catalogLoading ? (
                        <div className="text-xs text-[#A5A4C2]">جارٍ تحميل المكتبة...</div>
                      ) : !tmdbConfigured ? (
                        renderMissingCredentials()
                      ) : catalogError ? (
                        <div className="text-xs text-[#A5A4C2]">{catalogError}</div>
                      ) : (
                        renderPosterGrid(catalogItems)
                      )}
                    </>
                  )}

                  {moviesSourceTab === 'addons' && (
                    <>
                      {addonCatalogOptions.length === 0 ? (
                        <div className="rounded-2xl bg-[#101329] border border-[#282D54] p-7 flex flex-col gap-3">
                          <span className="text-xs font-semibold text-[#A682FF]">
                            كتالوجات إضافات STREMIO
                          </span>
                          <p className="text-xs text-[#A5A4C2]">
                            أضف إضافة Stremio تحتوي على قوائم أفلام أو مسلسلات من الإعدادات ← مدير الإضافات.
                          </p>
                          <div>
                            <button
                              type="button"
                              onClick={() => navigateToScreen('settings', true)}
                              className="px-4 py-2 rounded-xl bg-[#7541D8] text-xs font-semibold text-white"
                            >
                              فتح مدير الإضافات
                            </button>
                          </div>
                        </div>
                      ) : (
                        <>
                          <div className="flex flex-wrap gap-2">
                            {addonCatalogOptions.map((opt) => (
                              <button
                                key={opt.key}
                                type="button"
                                onClick={() => setSelectedAddonCatalogKey(opt.key)}
                                className={`px-3 py-1.5 rounded-lg text-[11px] font-medium border ${
                                  selectedAddonCatalogKey === opt.key
                                    ? 'bg-[#7541D8] text-white border-[#A682FF]'
                                    : 'bg-[#101329] text-[#A5A4C2] border-[#282D54]'
                                }`}
                              >
                                {opt.label}
                              </button>
                            ))}
                          </div>
                          {addonCatalogLoading ? (
                            <div className="text-xs text-[#A5A4C2]">جارٍ تحميل كتالوج الإضافة...</div>
                          ) : addonCatalogError ? (
                            <div className="text-xs text-[#A5A4C2]">{addonCatalogError}</div>
                          ) : addonCatalogItems.length === 0 ? (
                            <div className="rounded-2xl bg-[#101329] border border-[#282D54] p-7 text-xs text-[#A5A4C2]">
                              لم يُرجع هذا الكتالوج أي عناوين.
                            </div>
                          ) : (
                            <div className="grid grid-cols-2 sm:grid-cols-4 lg:grid-cols-5 gap-3.5">
                              {addonCatalogItems.map((item) => (
                                <button
                                  key={`${item.type}_${item.id}`}
                                  type="button"
                                  onClick={() => {
                                    const tmdbMatch = /^tmdb:(\d+)$/i.exec(item.id);
                                    if (tmdbMatch) {
                                      openDetails({
                                        id: Number.parseInt(tmdbMatch[1], 10),
                                        mediaType: item.type === 'series' ? 'tv' : 'movie',
                                        mediaKey: `${item.type === 'series' ? 'tv' : 'movie'}:${tmdbMatch[1]}`,
                                        title: item.name,
                                        overview: item.description,
                                        posterUrl: item.posterUrl,
                                        backdropUrl: item.backdropUrl,
                                        releaseDate: item.releaseInfo,
                                        releaseYear: item.releaseInfo.slice(0, 4),
                                        voteAverage: Number.parseFloat(item.rating || '0') || 0,
                                      });
                                      return;
                                    }
                                    const syntheticDetails: MediaDetails = {
                                      id: 0,
                                      imdbId: item.id.startsWith('tt') ? item.id : null,
                                      mediaType: item.type === 'series' ? 'tv' : 'movie',
                                      mediaKey: `addon:${item.type}:${item.id}`,
                                      title: item.name,
                                      overview: item.description,
                                      posterUrl: item.posterUrl,
                                      backdropUrl: item.backdropUrl,
                                      releaseDate: item.releaseInfo,
                                      releaseYear: item.releaseInfo.slice(0, 4),
                                      voteAverage: Number.parseFloat(item.rating || '0') || 0,
                                      runtimeLabel: '',
                                      genres: [],
                                      cast: [],
                                      seasons: [],
                                    };
                                    setDetailData(syntheticDetails);
                                    if (syntheticDetails.mediaType === 'tv') {
                                      setPromptSeasonInput(1);
                                      setPromptEpisodeInput(1);
                                      setAddonSeriesPromptItem(syntheticDetails);
                                    } else {
                                      resolveAndPlayTitle(syntheticDetails, null);
                                    }
                                  }}
                                  className={`group relative aspect-[2/3] rounded-xl overflow-hidden bg-[#101329] border border-[#282D54] hover:border-[#A682FF] text-right ${motionClass} hover:scale-[1.03]`}
                                >
                                  {item.posterUrl ? (
                                    <img
                                      src={item.posterUrl}
                                      alt={item.name}
                                      referrerPolicy="no-referrer"
                                      className="w-full h-full object-cover"
                                    />
                                  ) : (
                                    <div className="w-full h-full flex items-center justify-center bg-[#171B38]">
                                      <Film className="w-8 h-8 text-[#707091]" />
                                    </div>
                                  )}
                                  <div className="absolute inset-0 bg-gradient-to-t from-[#07070D]/95 via-[#07070D]/30 to-transparent" />
                                  <div className="absolute bottom-0 inset-x-0 p-3">
                                    <div className="text-xs font-semibold text-[#F4F3FA] line-clamp-2">
                                      {item.name}
                                    </div>
                                    <div className="text-[10px] text-[#A5A4C2] mt-0.5 tabular-nums">
                                      {[
                                        item.type === 'series' ? 'مسلسل' : 'فيلم',
                                        item.releaseInfo,
                                        item.rating ? `★ ${item.rating}` : null,
                                      ]
                                        .filter(Boolean)
                                        .join(' · ')}
                                    </div>
                                  </div>
                                </button>
                              ))}
                            </div>
                          )}
                        </>
                      )}
                    </>
                  )}

                  {moviesSourceTab === 'xtream' && (
                    <>
                      {!xtreamAccount || !xtreamAccount.isEnabled || !xtreamSessionPassword ? (
                        <div className="rounded-2xl bg-[#101329] border border-[#282D54] p-7 flex flex-col gap-3">
                          <span className="text-xs font-semibold text-[#A682FF]">
                            مكتبة XTREAM للأفلام والمسلسلات
                          </span>
                          <p className="text-xs text-[#A5A4C2]">
                            اربط حساب Xtream Codes الخاص بك من الإعدادات لتصفح ومشاهدة مكتبة الأفلام والمسلسلات.
                          </p>
                          <div>
                            <button
                              type="button"
                              onClick={() => navigateToScreen('settings', true)}
                              className="px-4 py-2 rounded-xl bg-[#7541D8] text-xs font-semibold text-white"
                            >
                              إعداد حساب Xtream
                            </button>
                          </div>
                        </div>
                      ) : (
                        <>
                          <div className="flex items-center gap-2.5">
                            <button
                              type="button"
                              onClick={() => setXtreamVodType('vod')}
                              className={`px-4 py-2 rounded-lg text-xs font-semibold border ${
                                xtreamVodType === 'vod'
                                  ? 'bg-[#7541D8] text-white border-[#A682FF]'
                                  : 'bg-[#101329] text-[#A5A4C2] border-[#282D54]'
                              }`}
                            >
                              أفلام VOD
                            </button>
                            <button
                              type="button"
                              onClick={() => setXtreamVodType('series')}
                              className={`px-4 py-2 rounded-lg text-xs font-semibold border ${
                                xtreamVodType === 'series'
                                  ? 'bg-[#7541D8] text-white border-[#A682FF]'
                                  : 'bg-[#101329] text-[#A5A4C2] border-[#282D54]'
                              }`}
                            >
                              مسلسلات
                            </button>
                          </div>

                          {xtreamCatalogLoading ? (
                            <div className="text-xs text-[#A5A4C2]">جارٍ تحميل مكتبة Xtream...</div>
                          ) : xtreamCatalogError ? (
                            <div className="text-xs text-[#A5A4C2]">{xtreamCatalogError}</div>
                          ) : xtreamVodType === 'vod' ? (
                            xtreamMovies.length === 0 ? (
                              <div className="rounded-2xl bg-[#101329] border border-[#282D54] p-7 text-xs text-[#A5A4C2]">
                                لا توجد أفلام مسجلة في هذا الحساب.
                              </div>
                            ) : (
                              <div className="grid grid-cols-2 sm:grid-cols-4 lg:grid-cols-5 gap-3.5">
                                {xtreamMovies.map((vod) => (
                                  <button
                                    key={vod.streamId}
                                    type="button"
                                    onClick={() =>
                                      setActivePlayerRequest({
                                        mediaKey: `xtream_vod_${vod.streamId}`,
                                        tmdbId: 0,
                                        mediaType: 'movie',
                                        title: vod.name,
                                        subtitleLabel: `Xtream · ${vod.containerExtension.toUpperCase()}`,
                                        posterUrl: vod.posterUrl,
                                        backdropUrl: vod.posterUrl,
                                        streamUrl: vod.streamUrl,
                                        initialPositionSec: 0,
                                      })
                                    }
                                    className={`group relative aspect-[2/3] rounded-xl overflow-hidden bg-[#101329] border border-[#282D54] hover:border-[#A682FF] text-right ${motionClass} hover:scale-[1.03]`}
                                  >
                                    {vod.posterUrl ? (
                                      <img
                                        src={vod.posterUrl}
                                        alt={vod.name}
                                        referrerPolicy="no-referrer"
                                        className="w-full h-full object-cover"
                                      />
                                    ) : (
                                      <div className="w-full h-full flex items-center justify-center bg-[#171B38]">
                                        <Film className="w-8 h-8 text-[#707091]" />
                                      </div>
                                    )}
                                    <div className="absolute inset-0 bg-gradient-to-t from-[#07070D]/95 via-[#07070D]/30 to-transparent" />
                                    <div className="absolute bottom-0 inset-x-0 p-3">
                                      <div className="text-xs font-semibold text-[#F4F3FA] line-clamp-2">
                                        {vod.name}
                                      </div>
                                      <div className="text-[10px] text-[#A5A4C2] mt-0.5 uppercase">
                                        {vod.containerExtension}
                                      </div>
                                    </div>
                                  </button>
                                ))}
                              </div>
                            )
                          ) : selectedXtreamSeries ? (
                            <div className="flex flex-col gap-3">
                              <div className="flex items-center justify-between">
                                <h3 className="font-display text-base font-semibold text-[#F4F3FA]">
                                  {selectedXtreamSeries.name} · الحلقات
                                </h3>
                                <button
                                  type="button"
                                  onClick={() => {
                                    setSelectedXtreamSeries(null);
                                    setXtreamEpisodes([]);
                                  }}
                                  className="px-3 py-1.5 rounded-lg bg-[#171B38] border border-[#282D54] text-xs font-semibold text-[#F4F3FA]"
                                >
                                  جميع المسلسلات
                                </button>
                              </div>
                              {xtreamEpisodes.length === 0 ? (
                                <div className="text-xs text-[#A5A4C2]">لا توجد حلقات متوفرة لهذا المسلسل.</div>
                              ) : (
                                <div className="flex flex-col gap-2">
                                  {xtreamEpisodes.map((ep) => (
                                    <button
                                      key={ep.id}
                                      type="button"
                                      onClick={() =>
                                        setActivePlayerRequest({
                                          mediaKey: `xtream_ep_${selectedXtreamSeries.seriesId}_s${ep.seasonNumber}_e${ep.episodeNumber}`,
                                          tmdbId: 0,
                                          mediaType: 'tv',
                                          title: selectedXtreamSeries.name,
                                          subtitleLabel: `م${ep.seasonNumber} ح${ep.episodeNumber} · ${ep.title}`,
                                          posterUrl: selectedXtreamSeries.posterUrl,
                                          backdropUrl: selectedXtreamSeries.posterUrl,
                                          streamUrl: ep.streamUrl,
                                          initialPositionSec: 0,
                                        })
                                      }
                                      className="w-full rounded-xl bg-[#101329] border border-[#282D54] hover:border-[#A682FF] px-4 py-3 flex items-center justify-between text-right"
                                    >
                                      <div className="min-w-0 pl-3">
                                        <div className="text-[10px] font-semibold text-[#A682FF] tabular-nums">
                                          الموسم {ep.seasonNumber} · الحلقة {ep.episodeNumber}
                                        </div>
                                        <div className="text-xs font-semibold text-[#F4F3FA] truncate">
                                          {ep.title}
                                        </div>
                                      </div>
                                      <Play className="w-4 h-4 text-[#A682FF] shrink-0" />
                                    </button>
                                  ))}
                                </div>
                              )}
                            </div>
                          ) : xtreamSeriesList.length === 0 ? (
                            <div className="rounded-2xl bg-[#101329] border border-[#282D54] p-7 text-xs text-[#A5A4C2]">
                              لا توجد مسلسلات في هذا الحساب.
                            </div>
                          ) : (
                            <div className="grid grid-cols-2 sm:grid-cols-4 lg:grid-cols-5 gap-3.5">
                              {xtreamSeriesList.map((ser) => (
                                <button
                                  key={ser.seriesId}
                                  type="button"
                                  onClick={() => loadXtreamSeriesEpisodes(ser)}
                                  className={`group relative aspect-[2/3] rounded-xl overflow-hidden bg-[#101329] border border-[#282D54] hover:border-[#A682FF] text-right ${motionClass} hover:scale-[1.03]`}
                                >
                                  {ser.posterUrl ? (
                                    <img
                                      src={ser.posterUrl}
                                      alt={ser.name}
                                      referrerPolicy="no-referrer"
                                      className="w-full h-full object-cover"
                                    />
                                  ) : (
                                    <div className="w-full h-full flex items-center justify-center bg-[#171B38]">
                                      <Film className="w-8 h-8 text-[#707091]" />
                                    </div>
                                  )}
                                  <div className="absolute inset-0 bg-gradient-to-t from-[#07070D]/95 via-[#07070D]/30 to-transparent" />
                                  <div className="absolute bottom-0 inset-x-0 p-3">
                                    <div className="text-xs font-semibold text-[#F4F3FA] line-clamp-2">
                                      {ser.name}
                                    </div>
                                    <div className="text-[10px] text-[#A5A4C2] mt-0.5 tabular-nums">
                                      {[ser.releaseDate.slice(0, 4), ser.rating > 0 ? `★ ${ser.rating.toFixed(1)}` : null]
                                        .filter(Boolean)
                                        .join(' · ') || 'مسلسل'}
                                    </div>
                                  </div>
                                </button>
                              ))}
                            </div>
                          )}
                        </>
                      )}
                    </>
                  )}
                </div>
              )}

              {activeScreen === 'my_list' && (
                <div className="flex flex-col gap-6">
                  <div className="flex items-center justify-between">
                    <div>
                      <h2 className="font-display text-2xl font-semibold text-[#F4F3FA]">قائمتي</h2>
                      <p className="text-xs text-[#A5A4C2]">
                        المفضلة وسجل الأعمال التي تمت مشاهدتها مؤخراً
                      </p>
                    </div>
                    <span className="text-xs font-medium text-[#A5A4C2] tabular-nums">
                      {favorites.length} في المفضلة
                    </span>
                  </div>

                  {favorites.length === 0 && recentlyViewed.length === 0 ? (
                    <div className="rounded-2xl bg-[#101329] border border-[#282D54] p-7 flex flex-col gap-3">
                      <span className="text-xs font-semibold text-[#A682FF]">القائمة فارغة</span>
                      <h3 className="font-display text-xl font-semibold text-[#F4F3FA]">
                        لم تُضف أي أعمال إلى قائمتك بعد
                      </h3>
                      <p className="text-xs text-[#A5A4C2] max-w-xl leading-relaxed">
                        احفظ أفلامك ومسلسلاتك المفضلة من الرئيسية أو البحث لتصل إليها بسرعة في أي وقت.
                      </p>
                    </div>
                  ) : (
                    <>
                      {favorites.length > 0 && (
                        <section className="flex flex-col gap-3">
                          <h3 className="font-display text-sm font-semibold text-[#F4F3FA]">
                            المفضلة
                          </h3>
                          {renderPosterGrid(favorites)}
                        </section>
                      )}
                      {recentlyViewed.length > 0 && (
                        <section className="flex flex-col gap-3">
                          <h3 className="font-display text-sm font-semibold text-[#F4F3FA]">
                            تمت مشاهدتها مؤخراً
                          </h3>
                          {renderPosterGrid(recentlyViewed)}
                        </section>
                      )}
                    </>
                  )}
                </div>
              )}

              {activeScreen === 'settings' && (
                <SettingsPreview
                  tmdbConfigured={tmdbConfigured}
                  openSubtitlesConfigured={openSubtitlesConfigured}
                  resolution={RESOLUTIONS[resolutionIdx]}
                  audioMode={AUDIO_MODES[audioIdx]}
                  autoFocusRail={autoFocusRail}
                  reducedMotion={reducedMotion}
                  metadataLanguage={METADATA_LANGUAGES[metadataLangIdx].label}
                  useAddonMetadata={useAddonMetadata}
                  subtitlePrefs={subtitlePrefs}
                  addons={addons}
                  xtreamAccount={xtreamAccount}
                  playlists={(() => {
                    try {
                      const raw = localStorage.getItem(IPTV_PLAYLISTS_STORAGE_KEY);
                      return raw ? (JSON.parse(raw) as PreviewPlaylistSummary[]) : [];
                    } catch {
                      return [];
                    }
                  })()}
                  cacheCounts={{
                    favorites: favorites.length,
                    recent: recentlyViewed.length,
                    watchProgress: watchProgressList.length,
                    addons: addons.length,
                  }}
                  onCycleResolution={() => setResolutionIdx((p) => (p + 1) % RESOLUTIONS.length)}
                  onCycleAudioMode={() => setAudioIdx((p) => (p + 1) % AUDIO_MODES.length)}
                  onToggleAutoFocusRail={() => setAutoFocusRail((p) => !p)}
                  onToggleReducedMotion={() => setReducedMotion((p) => !p)}
                  onCycleMetadataLanguage={() =>
                    setMetadataLangIdx((p) => (p + 1) % METADATA_LANGUAGES.length)
                  }
                  onToggleUseAddonMetadata={() => setUseAddonMetadata((p) => !p)}
                  onUpdateSubtitlePrefs={updateSubtitlePrefs}
                  onRefreshTmdbStatus={loadHome}
                  onRefreshOpenSubtitlesStatus={() =>
                    fetch('/api/subtitles/status')
                      .then((r) => r.json())
                      .then((d) => setOpenSubtitlesConfigured(Boolean(d?.configured)))
                      .catch(() => undefined)
                  }
                  onAddAddon={(entry) =>
                    setAddons((prev) => [
                      entry,
                      ...prev.filter((a) => a.addonUrl !== entry.addonUrl),
                    ])
                  }
                  onToggleAddon={(url) =>
                    setAddons((prev) =>
                      prev.map((a) => (a.addonUrl === url ? { ...a, isEnabled: !a.isEnabled } : a))
                    )
                  }
                  onRemoveAddon={(url) =>
                    setAddons((prev) => prev.filter((a) => a.addonUrl !== url))
                  }
                  onSaveXtream={(acc, sessionPass) => {
                    setXtreamAccount(acc);
                    setXtreamSessionPassword(acc && sessionPass ? sessionPass : '');
                  }}
                  onToggleXtreamEnabled={() =>
                    setXtreamAccount((prev) =>
                      prev ? { ...prev, isEnabled: !prev.isEnabled } : prev
                    )
                  }
                  onOpenLiveTv={() => navigateToScreen('live_tv', true)}
                  onClearRecent={() => setRecentlyViewed([])}
                  onClearWatchProgress={() => setWatchProgressList([])}
                  onClearAllCaches={() => {
                    setRecentlyViewed([]);
                    setWatchProgressList([]);
                    streamCacheRef.current.clear();
                  }}
                  openStreamEnabled={openStreamEnabled}
                  onToggleOpenStream={() => setOpenStreamEnabled((p) => !p)}
                />
              )}
            </div>
          )}
        </main>

        {/* Automatic Find & Play Resolution Progress Overlay */}
        {resolvingPlayback && (
          <div className="absolute inset-0 bg-[#07070D]/80 flex items-center justify-center z-30 p-6">
            <div className="rounded-2xl bg-[#101329] border border-[#A682FF]/60 p-6 max-w-sm w-full flex flex-col items-center gap-3 text-center">
              <Loader2 className="w-7 h-7 text-[#A682FF] animate-spin" />
              <div className="text-sm font-semibold text-[#F4F3FA]">جارٍ البحث عن أفضل مصدر تشغيل...</div>
              <div className="text-xs text-[#D8CAFF] truncate max-w-full">{resolvingTitle}</div>
            </div>
          </div>
        )}

        {/* Strict Episode Coordinate Picker (Addon Series without TMDB Season List) */}
        {addonSeriesPromptItem && (
          <div className="absolute inset-0 bg-[#07070D]/85 flex items-center justify-center z-30 p-6">
            <div className="rounded-2xl bg-[#101329] border border-[#282D54] p-6 max-w-sm w-full flex flex-col gap-3">
              <span className="text-[11px] font-semibold text-[#A682FF]">تحديد الحلقة بدقة</span>
              <h3 className="font-display text-base font-semibold text-[#F4F3FA]">
                {addonSeriesPromptItem.title}
              </h3>
              <p className="text-xs text-[#A5A4C2]">
                أدخل رقم الموسم ورقم الحلقة لتشغيل المصدر الدقيق للحلقة المطلوبة:
              </p>
              <div className="grid grid-cols-2 gap-2.5">
                <label className="flex flex-col gap-1 text-[11px] text-[#A5A4C2]">
                  الموسم
                  <input
                    type="number"
                    min={1}
                    value={promptSeasonInput}
                    onChange={(e) => setPromptSeasonInput(Math.max(1, Number(e.target.value) || 1))}
                    className="px-3 py-1.5 rounded-lg bg-[#0B0C1A] border border-[#282D54] text-xs text-[#F4F3FA]"
                  />
                </label>
                <label className="flex flex-col gap-1 text-[11px] text-[#A5A4C2]">
                  الحلقة
                  <input
                    type="number"
                    min={1}
                    value={promptEpisodeInput}
                    onChange={(e) => setPromptEpisodeInput(Math.max(1, Number(e.target.value) || 1))}
                    className="px-3 py-1.5 rounded-lg bg-[#0B0C1A] border border-[#282D54] text-xs text-[#F4F3FA]"
                  />
                </label>
              </div>
              <div className="flex items-center gap-2 pt-1">
                <button
                  type="button"
                  onClick={() => {
                    const target = addonSeriesPromptItem;
                    const ep: EpisodeItem = {
                      id: promptSeasonInput * 1000 + promptEpisodeInput,
                      seasonNumber: promptSeasonInput,
                      episodeNumber: promptEpisodeInput,
                      name: `الحلقة ${promptEpisodeInput}`,
                      overview: '',
                      airDate: '',
                      runtimeMinutes: null,
                      stillUrl: null,
                    };
                    setAddonSeriesPromptItem(null);
                    resolveAndPlayTitle(target, ep);
                  }}
                  className="inline-flex items-center gap-1.5 px-4 py-2 rounded-xl bg-[#7541D8] text-xs font-semibold text-white"
                >
                  <Play className="w-3.5 h-3.5" />
                  تشغيل الحلقة
                </button>
                <button
                  type="button"
                  onClick={() => setAddonSeriesPromptItem(null)}
                  className="px-4 py-2 rounded-xl bg-[#171B38] border border-[#282D54] text-xs font-semibold text-[#A5A4C2]"
                >
                  إلغاء
                </button>
              </div>
            </div>
          </div>
        )}

        {/* No Compatible Sources Notice Overlay (Never Falls Back to Sample Video) */}
        {playbackFailureNotice && (
          <div className="absolute inset-0 bg-[#07070D]/85 flex items-center justify-center z-30 p-6">
            <div className="rounded-2xl bg-[#101329] border border-[#282D54] p-6 max-w-md w-full flex flex-col gap-3">
              <span className="text-[11px] font-semibold text-[#FF4FA3]">تعذر بدء التشغيل التلقائي</span>
              <h3 className="font-display text-lg font-semibold text-[#F4F3FA]">
                {playbackFailureNotice.title}
              </h3>
              <p className="text-xs text-[#A5A4C2] leading-relaxed">
                {playbackFailureNotice.message}
              </p>
              <div className="flex flex-wrap items-center gap-2.5 pt-2">
                <button
                  type="button"
                  onClick={() => {
                    setPlaybackFailureNotice(null);
                    navigateToScreen('settings', true);
                  }}
                  className="px-4 py-2 rounded-xl bg-[#7541D8] hover:bg-[#8655E3] text-xs font-semibold text-white"
                >
                  الانتقال إلى الإعدادات
                </button>
                <button
                  type="button"
                  onClick={() => setPlaybackFailureNotice(null)}
                  className="px-4 py-2 rounded-xl bg-[#171B38] border border-[#282D54] text-xs font-semibold text-[#F4F3FA]"
                >
                  إغلاق
                </button>
              </div>
            </div>
          </div>
        )}

        {/* Fullscreen Video Player */}
        {activePlayerRequest && (
          <PreviewVideoPlayer
            request={activePlayerRequest}
            preferences={subtitlePrefs}
            onUpdatePreferences={updateSubtitlePrefs}
            onSaveProgress={(pos, dur, url) => saveWatchProgress(activePlayerRequest, pos, dur, url)}
            onLiveChannelChanged={(ch: LiveChannelQueuePreview) => {
              setCurrentlyPlayingChannelKey(ch.channelKey);
              setLastRemoteAction(`تم التحويل ← ${ch.name}`);
            }}
            onSourceActivated={(providerId) => {
              rememberWorkingProvider(
                activePlayerRequest.mediaType,
                activePlayerRequest.tmdbId,
                providerId
              );
              circuitBreakerRef.current.recordSuccess(providerId);
            }}
            onExit={() => setActivePlayerRequest(null)}
            remoteCommandSignal={playerRemoteSignal}
          />
        )}

        {/* Exit Confirmation Overlay */}
        {focusZone === 'exit_dialog' && (
          <div className="absolute inset-0 bg-[#07070D]/80 flex items-center justify-center z-30 p-6">
            <div className="rounded-2xl bg-[#101329] border border-[#282D54] p-7 max-w-md w-full flex flex-col gap-3">
              <h3 className="font-display text-xl font-semibold text-[#F4F3FA]">هل تريد الخروج من نوفا TV؟</h3>
              <p className="text-xs text-[#A5A4C2]">
                يمكنك متابعة التصفح والمشاهدة داخل التطبيق.
              </p>
              <div className="flex items-center gap-3 pt-2">
                <button
                  type="button"
                  onClick={() => setFocusZone('rail')}
                  className="px-4 py-2 rounded-xl text-xs font-semibold bg-[#7541D8] text-[#F4F3FA]"
                >
                  البقاء في التطبيق
                </button>
              </div>
            </div>
          </div>
        )}
      </div>

      {/* Interactive TV Remote Control Pad */}
      <aside className="rounded-2xl bg-[#0E1022] border border-[#282D54] p-5 flex flex-col gap-5">
        <div>
          <h3 className="font-display text-sm font-semibold text-[#F4F3FA]">جهاز التحكم عن بُعد</h3>
          <p className="text-[11px] text-[#A5A4C2]">استخدم الأزرار أو أسهم لوحة المفاتيح</p>
        </div>

        <div dir="ltr" className="mx-auto w-44 h-44 rounded-full bg-[#07070D] border border-[#282D54] grid grid-cols-3 grid-rows-3 p-2 gap-1.5">
          <div />
          <button
            type="button"
            aria-label="أعلى"
            onClick={() => handleDpad('up')}
            className="rounded-lg bg-[#151833] hover:bg-[#7541D8] text-[#F4F3FA] flex items-center justify-center transition-colors"
          >
            <ArrowUp className="w-4 h-4" />
          </button>
          <div />

          <button
            type="button"
            aria-label="يسار"
            onClick={() => handleDpad('left')}
            className="rounded-lg bg-[#151833] hover:bg-[#7541D8] text-[#F4F3FA] flex items-center justify-center transition-colors"
          >
            <ArrowLeft className="w-4 h-4" />
          </button>
          <button
            type="button"
            aria-label="موافق"
            onClick={() => handleDpad('center')}
            className="rounded-full bg-[#7541D8] hover:bg-[#A682FF] hover:text-[#07070D] text-[#F4F3FA] text-xs font-semibold flex items-center justify-center transition-colors"
          >
            موافق
          </button>
          <button
            type="button"
            aria-label="يمين"
            onClick={() => handleDpad('right')}
            className="rounded-lg bg-[#151833] hover:bg-[#7541D8] text-[#F4F3FA] flex items-center justify-center transition-colors"
          >
            <ArrowRight className="w-4 h-4" />
          </button>

          <div />
          <button
            type="button"
            aria-label="أسفل"
            onClick={() => handleDpad('down')}
            className="rounded-lg bg-[#151833] hover:bg-[#7541D8] text-[#F4F3FA] flex items-center justify-center transition-colors"
          >
            <ArrowDown className="w-4 h-4" />
          </button>
          <div />
        </div>

        <div className="grid grid-cols-2 gap-2.5">
          <button
            type="button"
            onClick={() => handleDpad('back')}
            className="py-2.5 px-3 rounded-xl bg-[#151833] hover:bg-[#1D2144] border border-[#282D54] text-xs font-medium text-[#F4F3FA] flex items-center justify-center gap-2 transition-colors whitespace-nowrap"
          >
            <RotateCcw className="w-3.5 h-3.5" />
            رجوع
          </button>
          <button
            type="button"
            onClick={() => {
              navigateToScreen('home', true);
              setLastRemoteAction('الرئيسية ← الشاشة الرئيسية');
            }}
            className="py-2.5 px-3 rounded-xl bg-[#151833] hover:bg-[#1D2144] border border-[#282D54] text-xs font-medium text-[#F4F3FA] flex items-center justify-center gap-2 transition-colors whitespace-nowrap"
          >
            <Home className="w-3.5 h-3.5" />
            الرئيسية
          </button>
        </div>

        <div className="border-t border-[#282D54] pt-4 flex flex-col gap-2 text-xs">
          <div className="flex items-center justify-between text-[#A5A4C2]">
            <span>الشاشة الحالية</span>
            <span className="text-[#F4F3FA] font-medium">
              {activeDetailTarget
                ? 'تفاصيل العمل'
                : NAV_ITEMS.find((i) => i.id === activeScreen)?.label}
            </span>
          </div>
          <div className="flex items-center justify-between text-[#A5A4C2]">
            <span>مكتبة البيانات</span>
            <span className="text-[#D8CAFF] font-medium">
              {tmdbConfigured ? 'متصل' : 'غير مفعّل'}
            </span>
          </div>
          <div className="text-[11px] text-[#707091] pt-1 truncate">
            {lastRemoteAction}
          </div>
        </div>
      </aside>
    </div>
  );
};
