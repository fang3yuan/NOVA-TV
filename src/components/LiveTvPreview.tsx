import React, { useCallback, useEffect, useMemo, useState } from 'react';
import {
  Bookmark,
  BookmarkCheck,
  ListPlus,
  Play,
  Plus,
  RefreshCw,
  Search,
  Trash2,
  Tv,
  X,
} from 'lucide-react';
import type { PreviewPlayerLaunchRequest } from './PreviewVideoPlayer';
import {
  hasExplicitNonArabOriginMarker,
  isArabicChannelPreview,
  sortChannelsArabicFirst,
} from '../utils/findAndPlay';

export type IptvCategory =
  | 'Sports'
  | 'News'
  | 'Movies'
  | 'Series'
  | 'Entertainment'
  | 'Kids'
  | 'Music'
  | 'Documentary'
  | 'Other';

const CATEGORIES: IptvCategory[] = [
  'Sports',
  'News',
  'Movies',
  'Series',
  'Entertainment',
  'Kids',
  'Music',
  'Documentary',
  'Other',
];

const CATEGORY_AR_LABELS: Record<IptvCategory, string> = {
  Sports: 'الرياضة',
  News: 'الأخبار',
  Movies: 'الأفلام',
  Series: 'المسلسلات',
  Entertainment: 'الترفيه',
  Kids: 'الأطفال',
  Music: 'الموسيقى',
  Documentary: 'الوثائقيات',
  Other: 'أخرى',
};

const PRESET_AR_NAMES: Record<string, string> = {
  iptv_org_arabic: 'القنوات العربية',
  iptv_org_sports: 'الرياضة',
  iptv_org_news: 'الأخبار',
  iptv_org_movies: 'الأفلام',
  iptv_org_series: 'المسلسلات',
  iptv_org_entertainment: 'الترفيه',
  iptv_org_kids: 'الأطفال',
  iptv_org_full: 'الفهرس الكامل',
};

export interface IptvPreset {
  sourceId: string;
  name: string;
  url: string;
  categoryHint: IptvCategory | null;
  description: string;
}

export interface IptvPlaylistSource {
  sourceId: string;
  name: string;
  url: string;
  isEnabled: boolean;
  isBuiltInCatalog: boolean;
  categoryHint: IptvCategory | null;
  epgUrl: string | null;
  channelCount: number;
  lastRefreshedAt: number;
  lastError: string | null;
}

export interface IptvChannelItem {
  channelKey: string;
  sourceId: string;
  sourceName: string;
  tvgId: string;
  name: string;
  logoUrl: string | null;
  streamUrl: string;
  category: IptvCategory;
  rawGroupTitle: string;
  language: string;
  country: string;
  epgNowTitle: string | null;
  epgNowWindow: string | null;
  userAgent?: string | null;
}

interface LiveTvPreviewProps {
  currentlyPlayingChannelKey: string | null;
  onPlayChannel: (request: PreviewPlayerLaunchRequest) => void;
}

const PLAYLISTS_STORAGE_KEY = 'nova_tv_iptv_playlists_v1';
const CHANNELS_STORAGE_KEY = 'nova_tv_iptv_channels_v1';
const FAVORITE_CHANNELS_KEY = 'nova_tv_iptv_favorites_v1';
const RECENT_CHANNELS_KEY = 'nova_tv_iptv_recent_v1';
const FILTER_STATE_KEY = 'nova_tv_iptv_filters_v1';
const AUTO_SEEDED_KEY = 'nova_tv_iptv_auto_seeded_v3';

type SidebarSection = 'all' | 'favorites' | 'recent' | IptvCategory;

function readJsonStorage<T>(key: string, fallback: T): T {
  try {
    const raw = localStorage.getItem(key);
    return raw ? (JSON.parse(raw) as T) : fallback;
  } catch {
    return fallback;
  }
}

function sanitizeCachedChannelsBySource(
  rawMap: Record<string, IptvChannelItem[]>
): Record<string, IptvChannelItem[]> {
  const cleaned: Record<string, IptvChannelItem[]> = {};
  for (const [sourceId, list] of Object.entries(rawMap || {})) {
    if (!Array.isArray(list)) continue;
    if (sourceId === 'iptv_org_arabic') {
      cleaned[sourceId] = list;
      continue;
    }
    cleaned[sourceId] = list.map((ch) => {
      if ((ch.language || '').toLowerCase() === 'arabic') {
        const cleanCheck = { ...ch, language: '' };
        if (hasExplicitNonArabOriginMarker(ch) || !isArabicChannelPreview(cleanCheck)) {
          return { ...ch, language: 'Unspecified' };
        }
      }
      return ch;
    });
  }
  return cleaned;
}

function getPresetDisplayName(sourceId: string, fallbackName: string): string {
  return PRESET_AR_NAMES[sourceId] || fallbackName.replace('IPTV-org · ', '');
}

export const LiveTvPreview: React.FC<LiveTvPreviewProps> = ({
  currentlyPlayingChannelKey,
  onPlayChannel,
}) => {
  const [presets, setPresets] = useState<IptvPreset[]>([]);
  const [playlists, setPlaylists] = useState<IptvPlaylistSource[]>(() =>
    readJsonStorage(PLAYLISTS_STORAGE_KEY, [])
  );
  const [channelsBySource, setChannelsBySource] = useState<Record<string, IptvChannelItem[]>>(() =>
    sanitizeCachedChannelsBySource(readJsonStorage(CHANNELS_STORAGE_KEY, {}))
  );
  const [favoriteUrls, setFavoriteUrls] = useState<string[]>(() =>
    readJsonStorage(FAVORITE_CHANNELS_KEY, [])
  );
  const [recentWatchedMap, setRecentWatchedMap] = useState<Record<string, number>>(() =>
    readJsonStorage(RECENT_CHANNELS_KEY, {})
  );

  const initialFilters = useMemo(
    () =>
      readJsonStorage<{
        section: SidebarSection;
        language: string;
        country: string;
        sourceId: string;
        search: string;
      }>(FILTER_STATE_KEY, {
        section: 'all',
        language: '',
        country: '',
        sourceId: '',
        search: '',
      }),
    []
  );

  const [activeSection, setActiveSection] = useState<SidebarSection>(initialFilters.section);
  const [selectedLanguage, setSelectedLanguage] = useState<string>(initialFilters.language);
  const [selectedCountry, setSelectedCountry] = useState<string>(initialFilters.country);
  const [selectedSourceId, setSelectedSourceId] = useState<string>(initialFilters.sourceId);
  const [searchQuery, setSearchQuery] = useState<string>(initialFilters.search);

  const [showPlaylistManager, setShowPlaylistManager] = useState<boolean>(false);
  const [curatedOnly, setCuratedOnly] = useState<boolean>(true);
  const [customLabel, setCustomLabel] = useState<string>('');
  const [customUrl, setCustomUrl] = useState<string>('');
  const [loadingSource, setLoadingSource] = useState<boolean>(false);
  const [statusMessage, setStatusMessage] = useState<string | null>(null);
  const [errorMessage, setErrorMessage] = useState<string | null>(null);

  const fetchAndStorePlaylist = useCallback(
    async (
      target: {
        sourceId: string;
        name: string;
        url: string;
        isBuiltInCatalog: boolean;
        categoryHint: IptvCategory | null;
      },
      useCurated = true,
      silent = false
    ) => {
      const displayName = getPresetDisplayName(target.sourceId, target.name);
      if (!silent) {
        setLoadingSource(true);
        setErrorMessage(null);
        setStatusMessage(`جارٍ تحميل ${displayName}...`);
      }

      try {
        const res = await fetch('/api/iptv/fetch', {
          method: 'POST',
          headers: { 'Content-Type': 'application/json' },
          body: JSON.stringify({
            sourceId: target.sourceId,
            name: target.name,
            url: target.url,
            categoryHint: target.categoryHint,
            curated: useCurated,
          }),
        });
        const data = await res.json();
        if (!res.ok) {
          const err = data?.error || `تعذر تحميل ${displayName}.`;
          if (!silent) {
            setErrorMessage(err);
            setStatusMessage(null);
          }
          setPlaylists((prev) => {
            const exists = prev.some((p) => p.sourceId === target.sourceId);
            if (!exists) return prev;
            return prev.map((p) => (p.sourceId === target.sourceId ? { ...p, lastError: err } : p));
          });
          if (!silent) setLoadingSource(false);
          return false;
        }

        const fetchedChannels: IptvChannelItem[] = Array.isArray(data.channels) ? data.channels : [];
        setChannelsBySource((prev) => ({
          ...prev,
          [target.sourceId]: fetchedChannels,
        }));

        const updatedSource: IptvPlaylistSource = {
          sourceId: target.sourceId,
          name: target.name,
          url: target.url,
          isEnabled: true,
          isBuiltInCatalog: target.isBuiltInCatalog,
          categoryHint: target.categoryHint,
          epgUrl: data.epgUrl || null,
          channelCount: fetchedChannels.length,
          lastRefreshedAt: Date.now(),
          lastError: null,
        };

        setPlaylists((prev) => {
          const others = prev.filter((p) => p.sourceId !== target.sourceId);
          // Always keep Arabic starter source first in priority order
          if (target.sourceId === 'iptv_org_arabic') {
            return [updatedSource, ...others];
          }
          const arabicSrc = others.find((p) => p.sourceId === 'iptv_org_arabic');
          const rest = others.filter((p) => p.sourceId !== 'iptv_org_arabic');
          return arabicSrc ? [arabicSrc, updatedSource, ...rest] : [updatedSource, ...rest];
        });

        if (!silent) {
          setStatusMessage(
            `تم تحميل ${fetchedChannels.length} قناة من ${displayName}${
              data.duplicatesRemoved > 0 ? ` (تم استبعاد ${data.duplicatesRemoved} مكررة)` : ''
            }.`
          );
        }
        return fetchedChannels.length > 0;
      } catch {
        if (!silent) {
          setErrorMessage(`تعذر الاتصال بمصدر القنوات: ${displayName}.`);
          setStatusMessage(null);
        }
        return false;
      } finally {
        if (!silent) setLoadingSource(false);
      }
    },
    []
  );

  useEffect(() => {
    let cancelled = false;
    fetch('/api/iptv/presets')
      .then((r) => r.json())
      .then(async (data) => {
        if (cancelled) return;
        const presetList: IptvPreset[] = Array.isArray(data?.presets) ? data.presets : [];
        setPresets(presetList);

        const starterIds: string[] = Array.isArray(data?.starterSourceIds)
          ? data.starterSourceIds
          : [
              'iptv_org_arabic',
              'iptv_org_sports',
              'iptv_org_news',
              'iptv_org_movies',
              'iptv_org_series',
              'iptv_org_entertainment',
              'iptv_org_kids',
            ];

        const alreadyAutoSeeded = localStorage.getItem(AUTO_SEEDED_KEY) === 'true';
        const existingPlaylists = readJsonStorage<IptvPlaylistSource[]>(PLAYLISTS_STORAGE_KEY, []);
        const existingChannels = readJsonStorage<Record<string, IptvChannelItem[]>>(
          CHANNELS_STORAGE_KEY,
          {}
        );

        const arabicChannelsCount = (existingChannels['iptv_org_arabic'] || []).length;
        const arabicPlaylistMissingOrDisabled =
          !existingPlaylists.some((p) => p.sourceId === 'iptv_org_arabic') || arabicChannelsCount === 0;

        if (
          presetList.length > 0 &&
          (!alreadyAutoSeeded || arabicPlaylistMissingOrDisabled)
        ) {
          setLoadingSource(true);
          setStatusMessage('جارٍ تحميل القنوات العربية والقنوات المختارة في كل قسم...');
          const existingBuiltInIds = new Set(
            existingPlaylists.filter((p) => p.isBuiltInCatalog).map((p) => p.sourceId)
          );
          const targets =
            existingPlaylists.length === 0
              ? presetList.filter((p) => starterIds.includes(p.sourceId))
              : !alreadyAutoSeeded
                ? presetList.filter(
                    (p) => p.sourceId === 'iptv_org_arabic' || existingBuiltInIds.has(p.sourceId)
                  )
                : presetList.filter((p) => p.sourceId === 'iptv_org_arabic');

          const results = await Promise.all(
            targets.map(async (preset) => ({
              sourceId: preset.sourceId,
              ok: await fetchAndStorePlaylist(
                {
                  sourceId: preset.sourceId,
                  name: preset.name,
                  url: preset.url,
                  isBuiltInCatalog: true,
                  categoryHint: preset.categoryHint,
                },
                true,
                true
              ),
            }))
          );

          if (!cancelled) {
            const arabicLoaded =
              !arabicPlaylistMissingOrDisabled ||
              results.some((r) => r.sourceId === 'iptv_org_arabic' && r.ok);
            if (arabicLoaded && results.some((r) => r.ok)) {
              try {
                localStorage.setItem(AUTO_SEEDED_KEY, 'true');
              } catch {
                // Ignore
              }
              setStatusMessage('جاهز · القنوات العربية تتصدر جميع الأقسام.');
            } else if (results.some((r) => r.ok)) {
              setStatusMessage('تم تحميل بعض القوائم — اضغط تحديث لإعادة جلب القنوات العربية.');
            } else {
              setErrorMessage('تعذر الوصول لمصادر القنوات العامة حالياً. اضغط تحديث أو أضف رابط M3U.');
              setStatusMessage(null);
            }
            setLoadingSource(false);
          }
        }
      })
      .catch(() => undefined);
    return () => {
      cancelled = true;
    };
  }, [fetchAndStorePlaylist]);

  useEffect(() => {
    try {
      localStorage.setItem(PLAYLISTS_STORAGE_KEY, JSON.stringify(playlists));
    } catch {
      // Ignore quota errors on large playlists
    }
  }, [playlists]);

  useEffect(() => {
    try {
      const compact: Record<string, IptvChannelItem[]> = {};
      for (const [k, list] of Object.entries(channelsBySource)) {
        compact[k] = list.slice(0, 600);
      }
      localStorage.setItem(CHANNELS_STORAGE_KEY, JSON.stringify(compact));
    } catch {
      // Ignore quota errors cleanly
    }
  }, [channelsBySource]);

  useEffect(() => {
    try {
      localStorage.setItem(FAVORITE_CHANNELS_KEY, JSON.stringify(favoriteUrls));
    } catch {
      // Ignore
    }
  }, [favoriteUrls]);

  useEffect(() => {
    try {
      localStorage.setItem(RECENT_CHANNELS_KEY, JSON.stringify(recentWatchedMap));
    } catch {
      // Ignore
    }
  }, [recentWatchedMap]);

  useEffect(() => {
    try {
      localStorage.setItem(
        FILTER_STATE_KEY,
        JSON.stringify({
          section: activeSection,
          language: selectedLanguage,
          country: selectedCountry,
          sourceId: selectedSourceId,
          search: searchQuery,
        })
      );
    } catch {
      // Ignore
    }
  }, [activeSection, selectedLanguage, selectedCountry, selectedSourceId, searchQuery]);

  // Deduplicated enabled channels with Arabic source/language preservation
  const allEnabledChannels = useMemo(() => {
    const enabled = playlists.filter((p) => p.isEnabled);
    const orderedIds = [
      ...enabled.filter((p) => p.sourceId === 'iptv_org_arabic').map((p) => p.sourceId),
      ...enabled.filter((p) => p.sourceId !== 'iptv_org_arabic').map((p) => p.sourceId),
    ];
    const deduped = new Map<string, IptvChannelItem>();
    for (const sourceId of orderedIds) {
      const list = channelsBySource[sourceId] || [];
      for (const ch of list) {
        const strippedPoison =
          ch.sourceId !== 'iptv_org_arabic' &&
          (ch.language || '').toLowerCase() === 'arabic' &&
          (hasExplicitNonArabOriginMarker(ch) || !isArabicChannelPreview({ ...ch, language: '' }))
            ? { ...ch, language: 'Unspecified' }
            : ch;
        const normalizedCh: IptvChannelItem = isArabicChannelPreview(strippedPoison)
          ? { ...strippedPoison, language: 'Arabic' }
          : strippedPoison;
        const existing = deduped.get(ch.streamUrl);
        if (!existing) {
          deduped.set(ch.streamUrl, normalizedCh);
        } else {
          const anyArabic = isArabicChannelPreview(existing) || isArabicChannelPreview(normalizedCh);
          deduped.set(ch.streamUrl, {
            ...existing,
            logoUrl: existing.logoUrl || normalizedCh.logoUrl,
            language: anyArabic
              ? 'Arabic'
              : existing.language === 'Unspecified'
                ? normalizedCh.language
                : existing.language,
            country: existing.country === 'Global' ? normalizedCh.country : existing.country,
            sourceId:
              normalizedCh.sourceId === 'iptv_org_arabic' ? normalizedCh.sourceId : existing.sourceId,
            sourceName:
              normalizedCh.sourceId === 'iptv_org_arabic'
                ? normalizedCh.sourceName
                : existing.sourceName,
          });
        }
      }
    }
    return Array.from(deduped.values());
  }, [playlists, channelsBySource]);

  const favoriteSet = useMemo(() => new Set(favoriteUrls), [favoriteUrls]);

  const categoryCounts = useMemo(() => {
    const counts: Record<IptvCategory, number> = {
      Sports: 0,
      News: 0,
      Movies: 0,
      Series: 0,
      Entertainment: 0,
      Kids: 0,
      Music: 0,
      Documentary: 0,
      Other: 0,
    };
    for (const ch of allEnabledChannels) {
      counts[ch.category] = (counts[ch.category] || 0) + 1;
    }
    return counts;
  }, [allEnabledChannels]);

  const availableLanguages = useMemo(() => {
    const langs = Array.from(
      new Set(allEnabledChannels.map((c) => c.language).filter((l) => l && l !== 'Unspecified'))
    );
    return langs.sort((a, b) => {
      if (a.toLowerCase() === 'arabic') return -1;
      if (b.toLowerCase() === 'arabic') return 1;
      return a.localeCompare(b);
    });
  }, [allEnabledChannels]);

  const availableCountries = useMemo(
    () =>
      Array.from(
        new Set(allEnabledChannels.map((c) => c.country).filter((c) => c && c !== 'Global'))
      ).sort(),
    [allEnabledChannels]
  );

  const enabledSources = useMemo(() => playlists.filter((p) => p.isEnabled), [playlists]);

  const filteredChannels = useMemo(() => {
    let base = allEnabledChannels;
    if (activeSection === 'favorites') {
      base = base.filter((ch) => favoriteSet.has(ch.streamUrl));
    } else if (activeSection === 'recent') {
      base = base
        .filter((ch) => (recentWatchedMap[ch.streamUrl] || 0) > 0)
        .sort((a, b) => (recentWatchedMap[b.streamUrl] || 0) - (recentWatchedMap[a.streamUrl] || 0));
    } else if (activeSection !== 'all') {
      base = base.filter((ch) => ch.category === activeSection);
    }

    const q = searchQuery.trim().toLowerCase();
    const matched = base.filter((ch) => {
      if (selectedLanguage && ch.language.toLowerCase() !== selectedLanguage.toLowerCase()) return false;
      if (selectedCountry && ch.country.toLowerCase() !== selectedCountry.toLowerCase()) return false;
      if (selectedSourceId && ch.sourceId !== selectedSourceId) return false;
      if (!q) return true;
      return (
        ch.name.toLowerCase().includes(q) ||
        ch.rawGroupTitle.toLowerCase().includes(q) ||
        ch.country.toLowerCase().includes(q) ||
        ch.language.toLowerCase().includes(q)
      );
    });

    if (activeSection === 'recent') {
      return matched;
    }

    // Place Arabic channels at the TOP of every section ('all', 'favorites', and all categories)
    return sortChannelsArabicFirst(
      matched.map((ch) => ({
        ...ch,
        id: ch.channelKey,
      }))
    );
  }, [
    allEnabledChannels,
    activeSection,
    favoriteSet,
    recentWatchedMap,
    selectedLanguage,
    selectedCountry,
    selectedSourceId,
    searchQuery,
  ]);

  const toggleFavorite = (streamUrl: string) => {
    setFavoriteUrls((prev) =>
      prev.includes(streamUrl) ? prev.filter((u) => u !== streamUrl) : [streamUrl, ...prev]
    );
  };

  const launchChannel = (channel: IptvChannelItem, index: number) => {
    setRecentWatchedMap((prev) => ({
      ...prev,
      [channel.streamUrl]: Date.now(),
    }));

    const queue = filteredChannels.slice(0, 150).map((ch) => ({
      channelKey: ch.channelKey,
      name: ch.name,
      categoryLabel: CATEGORY_AR_LABELS[ch.category] || ch.category,
      language: ch.language === 'Arabic' ? 'العربية' : ch.language,
      country: ch.country,
      streamUrl: ch.streamUrl,
      epgSummary: ch.epgNowTitle,
      userAgent: ch.userAgent ?? null,
    }));

    const subtitle = [
      CATEGORY_AR_LABELS[channel.category] || channel.category,
      channel.language !== 'Unspecified'
        ? channel.language === 'Arabic'
          ? 'العربية'
          : channel.language
        : null,
      channel.country !== 'Global' ? channel.country : null,
    ]
      .filter(Boolean)
      .join(' · ');

    onPlayChannel({
      mediaKey: `live_${channel.channelKey}`,
      tmdbId: 0,
      mediaType: 'tv',
      title: channel.name,
      subtitleLabel: subtitle,
      posterUrl: channel.logoUrl,
      backdropUrl: null,
      streamUrl: channel.streamUrl,
      initialPositionSec: 0,
      customUserAgent: channel.userAgent || undefined,
      isLiveStream: true,
      liveChannelKey: channel.channelKey,
      liveChannels: queue,
      initialLiveChannelIndex: index,
      epgSummary: channel.epgNowTitle,
    });
  };

  const handleAddCustom = (e: React.FormEvent) => {
    e.preventDefault();
    const cleaned = customUrl.trim();
    if (!cleaned) return;
    const label = customLabel.trim() || cleaned.split('/').pop()?.split('?')[0] || 'قائمة مخصصة';
    const sourceId = `custom_${Date.now()}`;
    setCustomLabel('');
    setCustomUrl('');
    fetchAndStorePlaylist(
      {
        sourceId,
        name: label,
        url: cleaned,
        isBuiltInCatalog: false,
        categoryHint: null,
      },
      curatedOnly
    );
  };

  const activeChannel = allEnabledChannels.find((c) => c.channelKey === currentlyPlayingChannelKey);

  const sectionTitleAr =
    activeSection === 'all'
      ? 'كل القنوات'
      : activeSection === 'favorites'
        ? 'المفضلة'
        : activeSection === 'recent'
          ? 'شوهدت مؤخراً'
          : CATEGORY_AR_LABELS[activeSection] || activeSection;

  return (
    <div className="relative flex gap-4 h-full min-h-[430px]">
      {/* Categories Sidebar */}
      <aside className="w-48 shrink-0 rounded-2xl bg-[#0B0C1A] border border-[#282D54] p-2.5 flex flex-col gap-1 overflow-y-auto">
        <div className="px-2 py-1 text-[10px] font-semibold text-[#A682FF]">القنوات</div>
        {[
          { id: 'all' as const, label: 'كل القنوات', count: allEnabledChannels.length },
          {
            id: 'favorites' as const,
            label: 'المفضلة',
            count: allEnabledChannels.filter((c) => favoriteSet.has(c.streamUrl)).length,
          },
          {
            id: 'recent' as const,
            label: 'شوهدت مؤخراً',
            count: allEnabledChannels.filter((c) => (recentWatchedMap[c.streamUrl] || 0) > 0).length,
          },
        ].map((item) => (
          <button
            key={item.id}
            type="button"
            onClick={() => setActiveSection(item.id)}
            className={`w-full rounded-xl px-3 py-1.5 text-right text-xs font-medium flex items-center justify-between transition-colors ${
              activeSection === item.id
                ? 'bg-[#7541D8] text-white'
                : 'text-[#A5A4C2] hover:bg-[#101329] hover:text-[#F4F3FA]'
            }`}
          >
            <span className="truncate">{item.label}</span>
            <span className="text-[10px] opacity-80 tabular-nums">{item.count}</span>
          </button>
        ))}

        <div className="px-2 pt-2 pb-1 text-[10px] font-semibold text-[#A682FF]">الأقسام</div>
        {CATEGORIES.map((cat) => (
          <button
            key={cat}
            type="button"
            onClick={() => setActiveSection(cat)}
            className={`w-full rounded-xl px-3 py-1.5 text-right text-xs font-medium flex items-center justify-between transition-colors ${
              activeSection === cat
                ? 'bg-[#7541D8] text-white'
                : 'text-[#A5A4C2] hover:bg-[#101329] hover:text-[#F4F3FA]'
            }`}
          >
            <span className="truncate">{CATEGORY_AR_LABELS[cat]}</span>
            <span className="text-[10px] opacity-80 tabular-nums">{categoryCounts[cat] || 0}</span>
          </button>
        ))}
      </aside>

      {/* Main Channels Column */}
      <div className="flex-1 min-w-0 flex flex-col gap-3">
        <div className="flex items-center justify-between gap-3">
          <div className="min-w-0">
            <h2 className="font-display text-xl font-semibold text-[#F4F3FA] truncate">
              البث المباشر · {sectionTitleAr}
            </h2>
            <p className="text-[11px] text-[#A5A4C2] truncate tabular-nums">
              {activeChannel
                ? `يُعرض الآن: ${activeChannel.name}`
                : `${filteredChannels.length} قناة ظاهرة · ${enabledSources.length} مصادر مفعّلة`}
            </p>
          </div>

          <div className="flex items-center gap-2 shrink-0">
            <button
              type="button"
              disabled={loadingSource}
              onClick={async () => {
                const nextCurated = !curatedOnly;
                setCuratedOnly(nextCurated);
                if (enabledSources.length > 0) {
                  setLoadingSource(true);
                  setStatusMessage(
                    nextCurated
                      ? 'جارٍ التبديل إلى القنوات العربية والمختارة...'
                      : 'جارٍ تحميل كافة القنوات المتاحة...'
                  );
                  await Promise.all(
                    enabledSources.map((src) =>
                      fetchAndStorePlaylist(
                        {
                          sourceId: src.sourceId,
                          name: src.name,
                          url: src.url,
                          isBuiltInCatalog: src.isBuiltInCatalog,
                          categoryHint: src.categoryHint,
                        },
                        nextCurated,
                        true
                      )
                    )
                  );
                  setLoadingSource(false);
                  setStatusMessage(
                    nextCurated
                      ? 'الوضع: القنوات العربية تتصدر الأقسام.'
                      : 'الوضع: عرض جميع القنوات مع أولوية القنوات العربية.'
                  );
                }
              }}
              className={`inline-flex items-center gap-1.5 px-3 py-1.5 rounded-xl border text-xs font-semibold ${
                curatedOnly
                  ? 'bg-[#3A1E6E] border-[#A682FF] text-white'
                  : 'bg-[#171B38] border-[#282D54] text-[#D8CAFF]'
              }`}
            >
              {curatedOnly ? 'العربية والمختارة' : 'كل القنوات'}
            </button>
            <button
              type="button"
              disabled={loadingSource || enabledSources.length === 0}
              onClick={async () => {
                setLoadingSource(true);
                await Promise.all(
                  enabledSources.map((src) =>
                    fetchAndStorePlaylist(
                      {
                        sourceId: src.sourceId,
                        name: src.name,
                        url: src.url,
                        isBuiltInCatalog: src.isBuiltInCatalog,
                        categoryHint: src.categoryHint,
                      },
                      curatedOnly,
                      true
                    )
                  )
                );
                setLoadingSource(false);
                setStatusMessage('تم تحديث القنوات بنجاح.');
              }}
              className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-xl bg-[#171B38] border border-[#282D54] hover:border-[#A682FF] text-xs font-semibold text-[#F4F3FA] disabled:opacity-50"
            >
              <RefreshCw className={`w-3.5 h-3.5 ${loadingSource ? 'animate-spin' : ''}`} />
              تحديث
            </button>
            <button
              type="button"
              onClick={() => setShowPlaylistManager(true)}
              className="inline-flex items-center gap-1.5 px-3.5 py-1.5 rounded-xl bg-[#7541D8] hover:bg-[#8655E3] text-xs font-semibold text-white"
            >
              <ListPlus className="w-3.5 h-3.5" />
              القوائم
            </button>
          </div>
        </div>

        {/* Search + Secondary Filters */}
        <div className="grid grid-cols-1 sm:grid-cols-[1fr_auto_auto_auto] gap-2">
          <div className="flex items-center gap-2 px-3 py-1.5 rounded-xl bg-[#101329] border border-[#282D54] focus-within:border-[#A682FF]">
            <Search className="w-3.5 h-3.5 text-[#707091] shrink-0" />
            <input
              type="text"
              value={searchQuery}
              onChange={(e) => setSearchQuery(e.target.value)}
              placeholder="ابحث عن قناة، لغة، أو دولة..."
              className="w-full bg-transparent text-xs text-[#F4F3FA] placeholder-[#707091] focus:outline-none"
            />
          </div>

          <select
            value={selectedLanguage}
            onChange={(e) => setSelectedLanguage(e.target.value)}
            aria-label="تصفية حسب اللغة"
            className="px-2.5 py-1.5 rounded-xl bg-[#101329] border border-[#282D54] text-xs text-[#F4F3FA] focus:outline-none focus:border-[#A682FF]"
          >
            <option value="">اللغة: الكل</option>
            {availableLanguages.map((lang) => (
              <option key={lang} value={lang}>
                {lang === 'Arabic' ? 'العربية' : lang}
              </option>
            ))}
          </select>

          <select
            value={selectedCountry}
            onChange={(e) => setSelectedCountry(e.target.value)}
            aria-label="تصفية حسب الدولة"
            className="px-2.5 py-1.5 rounded-xl bg-[#101329] border border-[#282D54] text-xs text-[#F4F3FA] focus:outline-none focus:border-[#A682FF]"
          >
            <option value="">الدولة: الكل</option>
            {availableCountries.map((c) => (
              <option key={c} value={c}>
                {c}
              </option>
            ))}
          </select>

          <select
            value={selectedSourceId}
            onChange={(e) => setSelectedSourceId(e.target.value)}
            aria-label="تصفية حسب المصدر"
            className="px-2.5 py-1.5 rounded-xl bg-[#101329] border border-[#282D54] text-xs text-[#F4F3FA] focus:outline-none focus:border-[#A682FF]"
          >
            <option value="">المصدر: الكل</option>
            {enabledSources.map((src) => (
              <option key={src.sourceId} value={src.sourceId}>
                {getPresetDisplayName(src.sourceId, src.name)}
              </option>
            ))}
          </select>
        </div>

        {(statusMessage || errorMessage) && (
          <div
            className={`text-[11px] px-3 py-1.5 rounded-lg border ${
              errorMessage
                ? 'bg-[#2A1023] border-[#FF4FA3]/40 text-[#FF9BCE]'
                : 'bg-[#171B38] border-[#282D54] text-[#D8CAFF]'
            }`}
          >
            {errorMessage || statusMessage}
          </div>
        )}

        {/* Channel List or Empty State */}
        {allEnabledChannels.length === 0 ? (
          <div className="rounded-2xl bg-[#101329] border border-[#282D54] p-6 flex flex-col gap-3">
            <span className="text-[11px] font-semibold text-[#A682FF]">
              {loadingSource ? 'جارٍ تحميل القنوات...' : 'البث المباشر جاهز'}
            </span>
            <h3 className="font-display text-lg font-semibold text-[#F4F3FA]">
              {loadingSource
                ? 'جارٍ جلب القنوات العربية وأبرز قنوات الأقسام'
                : 'فعّل باقة القنوات أو أضف قائمة M3U خاصة بك'}
            </h3>
            <p className="text-xs text-[#A5A4C2] leading-relaxed">
              {loadingSource
                ? 'يتم تلقائياً ترتيب القنوات العربية في صدارة كل قسم واستبعاد الروابط المعطلة.'
                : 'تظهر القنوات العربية في مقدمة كل قسم تلقائياً عند التفعيل، ويمكنك إضافة روابط IPTV خاصة.'}
            </p>
            <div className="flex flex-wrap gap-2 pt-1">
              {presets.slice(0, 7).map((preset) => (
                <button
                  key={preset.sourceId}
                  type="button"
                  disabled={loadingSource}
                  onClick={() =>
                    fetchAndStorePlaylist(
                      {
                        sourceId: preset.sourceId,
                        name: preset.name,
                        url: preset.url,
                        isBuiltInCatalog: true,
                        categoryHint: preset.categoryHint,
                      },
                      curatedOnly
                    )
                  }
                  className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-xl bg-[#171B38] border border-[#282D54] hover:border-[#A682FF] text-xs font-medium text-[#F4F3FA] disabled:opacity-50"
                >
                  <Plus className="w-3 h-3 text-[#A682FF]" />
                  {getPresetDisplayName(preset.sourceId, preset.name)}
                </button>
              ))}
              <button
                type="button"
                onClick={() => setShowPlaylistManager(true)}
                className="inline-flex items-center gap-1.5 px-3.5 py-1.5 rounded-xl bg-[#7541D8] hover:bg-[#8655E3] text-xs font-semibold text-white"
              >
                إضافة رابط M3U مخصص
              </button>
            </div>
          </div>
        ) : filteredChannels.length === 0 ? (
          <div className="rounded-2xl bg-[#101329] border border-[#282D54] p-6 flex flex-col gap-2.5 items-start">
            <p className="text-xs text-[#A5A4C2]">لا توجد قنوات مطابقة للتصفية الحالية.</p>
            <button
              type="button"
              onClick={() => {
                setActiveSection('all');
                setSelectedLanguage('');
                setSelectedCountry('');
                setSelectedSourceId('');
                setSearchQuery('');
              }}
              className="px-3.5 py-1.5 rounded-xl bg-[#7541D8] text-xs font-semibold text-white"
            >
              إعادة ضبط التصفية
            </button>
          </div>
        ) : (
          <div className="flex-1 overflow-y-auto flex flex-col gap-2 pl-1 min-h-0">
            {filteredChannels.slice(0, 150).map((ch, idx) => {
              const isPlayingNow = ch.channelKey === currentlyPlayingChannelKey;
              const isFav = favoriteSet.has(ch.streamUrl);
              const isAr = isArabicChannelPreview(ch);
              const safeLogoUrl =
                ch.logoUrl && !ch.logoUrl.includes('static.wikia.nocookie.net')
                  ? ch.logoUrl
                  : null;
              return (
                <div key={ch.channelKey} className="flex items-center gap-2">
                  <button
                    type="button"
                    onClick={() => launchChannel(ch, idx)}
                    className={`flex-1 min-w-0 rounded-xl px-3.5 py-2.5 border flex items-center gap-3 text-right transition-colors ${
                      isPlayingNow
                        ? 'bg-[#3A1E6E] border-[#A682FF]'
                        : 'bg-[#101329] border-[#282D54] hover:border-[#A682FF]'
                    }`}
                  >
                    <div className="w-10 h-10 rounded-lg bg-[#0B0C1A] border border-[#1F2342] flex items-center justify-center shrink-0 overflow-hidden">
                      {safeLogoUrl ? (
                        <img
                          src={safeLogoUrl}
                          alt={ch.name}
                          referrerPolicy="no-referrer"
                          onError={(e) => {
                            e.currentTarget.style.display = 'none';
                          }}
                          className="w-full h-full object-contain p-1"
                        />
                      ) : (
                        <Tv className="w-4 h-4 text-[#A682FF]" />
                      )}
                    </div>

                    <div className="flex-1 min-w-0">
                      <div className="flex items-center gap-2">
                        <span className="text-xs font-semibold text-[#F4F3FA] truncate">{ch.name}</span>
                        {isAr && (
                          <span className="px-1.5 py-0.5 rounded bg-[#7541D8]/30 text-[#D8CAFF] text-[9px] font-semibold shrink-0">
                            عربية
                          </span>
                        )}
                        {isPlayingNow && (
                          <span className="px-1.5 py-0.5 rounded bg-[#FF4FA3]/20 text-[#FF82C1] text-[9px] font-semibold shrink-0">
                            يُعرض الآن
                          </span>
                        )}
                      </div>
                      <div className="text-[11px] text-[#A5A4C2] truncate">
                        {[
                          CATEGORY_AR_LABELS[ch.category] || ch.category,
                          ch.language !== 'Unspecified'
                            ? ch.language === 'Arabic'
                              ? 'العربية'
                              : ch.language
                            : null,
                          ch.country !== 'Global' ? ch.country : null,
                          getPresetDisplayName(ch.sourceId, ch.sourceName),
                        ]
                          .filter(Boolean)
                          .join(' · ')}
                      </div>
                    </div>

                    <Play className="w-3.5 h-3.5 text-[#A682FF] shrink-0" />
                  </button>

                  <button
                    type="button"
                    aria-label={isFav ? 'إزالة من المفضلة' : 'إضافة إلى المفضلة'}
                    onClick={() => toggleFavorite(ch.streamUrl)}
                    className={`w-10 h-14 rounded-xl border flex items-center justify-center shrink-0 ${
                      isFav
                        ? 'bg-[#3A1E6E] border-[#A682FF] text-white'
                        : 'bg-[#101329] border-[#282D54] text-[#A5A4C2] hover:border-[#A682FF]'
                    }`}
                  >
                    {isFav ? <BookmarkCheck className="w-4 h-4" /> : <Bookmark className="w-4 h-4" />}
                  </button>
                </div>
              );
            })}
            {filteredChannels.length > 150 && (
              <div className="text-[11px] text-[#707091] text-center py-2">
                يتم عرض أول 150 من أصل {filteredChannels.length} قناة (استخدم البحث أو الأقسام للتخصيص)
              </div>
            )}
          </div>
        )}
      </div>

      {/* Playlist Manager Modal */}
      {showPlaylistManager && (
        <div className="absolute inset-0 bg-[#07070D]/90 z-30 flex items-center justify-center p-4">
          <div className="w-full max-w-2xl max-h-full overflow-y-auto rounded-2xl bg-[#0B0C1A] border border-[#282D54] p-5 flex flex-col gap-4">
            <div className="flex items-center justify-between">
              <div>
                <h3 className="font-display text-base font-semibold text-[#F4F3FA]">
                  إدارة قوائم البث المباشر (IPTV)
                </h3>
                <p className="text-[11px] text-[#A5A4C2]">
                  أضف قوائم M3U/M3U8 خاصة أو تحكم في باقات القنوات المتاحة
                </p>
              </div>
              <button
                type="button"
                onClick={() => setShowPlaylistManager(false)}
                className="p-1.5 rounded-lg bg-[#171B38] text-[#A5A4C2] hover:text-white"
              >
                <X className="w-4 h-4" />
              </button>
            </div>

            <form
              onSubmit={handleAddCustom}
              className="rounded-xl bg-[#101329] border border-[#282D54] p-3.5 flex flex-col gap-2.5"
            >
              <span className="text-xs font-semibold text-[#F4F3FA]">إضافة رابط قائمة M3U / M3U8</span>
              <div className="grid grid-cols-1 sm:grid-cols-[0.4fr_0.6fr] gap-2">
                <input
                  type="text"
                  value={customLabel}
                  onChange={(e) => setCustomLabel(e.target.value)}
                  placeholder="اسم القائمة (اختياري)"
                  className="px-3 py-1.5 rounded-lg bg-[#0B0C1A] border border-[#282D54] text-xs text-[#F4F3FA] placeholder-[#707091] focus:outline-none focus:border-[#A682FF]"
                />
                <input
                  type="url"
                  dir="ltr"
                  value={customUrl}
                  onChange={(e) => setCustomUrl(e.target.value)}
                  placeholder="https://example.com/playlist.m3u8"
                  className="px-3 py-1.5 rounded-lg bg-[#0B0C1A] border border-[#282D54] text-xs text-[#F4F3FA] placeholder-[#707091] focus:outline-none focus:border-[#A682FF]"
                />
              </div>
              <button
                type="submit"
                disabled={loadingSource}
                className="self-start inline-flex items-center gap-1.5 px-3.5 py-1.5 rounded-xl bg-[#7541D8] hover:bg-[#8655E3] text-xs font-semibold text-white"
              >
                <Plus className="w-3.5 h-3.5" />
                {loadingSource ? 'جارٍ التحميل...' : 'إضافة وتحميل القائمة'}
              </button>
            </form>

            {playlists.length > 0 && (
              <div className="flex flex-col gap-2">
                <span className="text-xs font-semibold text-[#F4F3FA]">
                  المصادر المضافة ({playlists.length})
                </span>
                {playlists.map((src) => (
                  <div
                    key={src.sourceId}
                    className="rounded-xl bg-[#101329] border border-[#282D54] p-3 flex items-center justify-between gap-3"
                  >
                    <div className="min-w-0">
                      <div className="text-xs font-semibold text-[#F4F3FA] truncate">
                        {getPresetDisplayName(src.sourceId, src.name)}
                      </div>
                      <div className="text-[10px] text-[#A5A4C2] truncate tabular-nums">
                        {src.channelCount} قناة · <span dir="ltr">{src.url}</span>
                      </div>
                    </div>
                    <div className="flex items-center gap-1.5 shrink-0">
                      <button
                        type="button"
                        onClick={() =>
                          setPlaylists((prev) =>
                            prev.map((p) =>
                              p.sourceId === src.sourceId ? { ...p, isEnabled: !p.isEnabled } : p
                            )
                          )
                        }
                        className={`px-2.5 py-1 rounded-lg text-[11px] font-medium border ${
                          src.isEnabled
                            ? 'bg-[#3A1E6E] border-[#A682FF] text-white'
                            : 'bg-[#0B0C1A] border-[#282D54] text-[#A5A4C2]'
                        }`}
                      >
                        {src.isEnabled ? 'مفعّل' : 'معطّل'}
                      </button>
                      <button
                        type="button"
                        onClick={() =>
                          fetchAndStorePlaylist(
                            {
                              sourceId: src.sourceId,
                              name: src.name,
                              url: src.url,
                              isBuiltInCatalog: src.isBuiltInCatalog,
                              categoryHint: src.categoryHint,
                            },
                            curatedOnly
                          )
                        }
                        className="p-1.5 rounded-lg bg-[#171B38] text-[#D8CAFF] hover:text-white"
                        title="تحديث القائمة"
                      >
                        <RefreshCw className="w-3.5 h-3.5" />
                      </button>
                      <button
                        type="button"
                        onClick={() => {
                          setPlaylists((prev) => prev.filter((p) => p.sourceId !== src.sourceId));
                          setChannelsBySource((prev) => {
                            const next = { ...prev };
                            delete next[src.sourceId];
                            return next;
                          });
                        }}
                        className="p-1.5 rounded-lg bg-[#171B38] text-[#FF9BCE] hover:text-white"
                        title="حذف القائمة"
                      >
                        <Trash2 className="w-3.5 h-3.5" />
                      </button>
                    </div>
                  </div>
                ))}
              </div>
            )}

            <div className="flex flex-col gap-2">
              <span className="text-xs font-semibold text-[#D8CAFF]">باقات البث المباشر الجاهزة</span>
              <div className="flex flex-wrap gap-1.5">
                {presets.map((preset) => (
                  <button
                    key={preset.sourceId}
                    type="button"
                    disabled={loadingSource}
                    onClick={() =>
                      fetchAndStorePlaylist(
                        {
                          sourceId: preset.sourceId,
                          name: preset.name,
                          url: preset.url,
                          isBuiltInCatalog: true,
                          categoryHint: preset.categoryHint,
                        },
                        curatedOnly
                      )
                    }
                    className="px-2.5 py-1.5 rounded-lg bg-[#101329] border border-[#282D54] hover:border-[#A682FF] text-[11px] text-[#F4F3FA]"
                  >
                    تحميل {getPresetDisplayName(preset.sourceId, preset.name)}
                  </button>
                ))}
              </div>
            </div>
          </div>
        </div>
      )}
    </div>
  );
};
