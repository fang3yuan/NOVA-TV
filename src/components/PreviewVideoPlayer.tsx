import React, { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import Hls from 'hls.js';
import {
  ArrowRight,
  AudioLines,
  Captions,
  FastForward,
  Link2,
  Pause,
  Play,
  RefreshCw,
  Rewind,
  Search,
  SkipBack,
  SkipForward,
  Tv,
  X,
} from 'lucide-react';
import { FailoverStateMachine, RankedStreamSource, type StreamSubtitleCandidate } from '../utils/findAndPlay';

export type SubtitleFontSizeOption = 'Small' | 'Medium' | 'Large' | 'Extra Large';
export type SubtitleColorOption = 'Crisp White' | 'Cinema Gold' | 'Soft Violet' | 'Cool Cyan';

export const SUBTITLE_FONT_SIZES: SubtitleFontSizeOption[] = ['Small', 'Medium', 'Large', 'Extra Large'];
export const SUBTITLE_COLORS: SubtitleColorOption[] = [
  'Crisp White',
  'Cinema Gold',
  'Soft Violet',
  'Cool Cyan',
];

export const SUBTITLE_FONT_SIZE_AR: Record<SubtitleFontSizeOption, string> = {
  Small: 'صغير',
  Medium: 'متوسط',
  Large: 'كبير',
  'Extra Large': 'كبير جداً',
};

export const SUBTITLE_COLOR_AR: Record<SubtitleColorOption, string> = {
  'Crisp White': 'أبيض ناصع',
  'Cinema Gold': 'ذهبي سينمائي',
  'Soft Violet': 'بنفسجي ناعم',
  'Cool Cyan': 'سماوي هادئ',
};

const SUBTITLE_COLOR_HEX: Record<SubtitleColorOption, string> = {
  'Crisp White': '#F4F3FA',
  'Cinema Gold': '#FFD86B',
  'Soft Violet': '#D8CAFF',
  'Cool Cyan': '#7CE8FF',
};

const SUBTITLE_SIZE_CLASS: Record<SubtitleFontSizeOption, string> = {
  Small: 'text-xs',
  Medium: 'text-sm',
  Large: 'text-base',
  'Extra Large': 'text-lg',
};

export interface PlayerSubtitlePreferences {
  preferArabicSubtitles: boolean;
  subtitleFontSize: SubtitleFontSizeOption;
  subtitleColor: SubtitleColorOption;
  subtitleSyncOffsetMs: number;
  subtitleAddonUrl: string;
}

export interface LiveChannelQueuePreview {
  channelKey: string;
  name: string;
  categoryLabel: string;
  language: string;
  country: string;
  streamUrl: string;
  userAgent?: string | null;
  epgSummary?: string | null;
}

export interface PreviewPlayerLaunchRequest {
  mediaKey: string;
  tmdbId: number;
  mediaType: 'movie' | 'tv';
  title: string;
  subtitleLabel: string;
  posterUrl: string | null;
  backdropUrl: string | null;
  streamUrl: string;
  initialPositionSec: number;
  customSubtitleUrl?: string;
  customUserAgent?: string;
  customHeaderToken?: string | null;
  subtitles?: StreamSubtitleCandidate[];
  isLiveStream?: boolean;
  liveChannelKey?: string;
  liveChannels?: LiveChannelQueuePreview[];
  initialLiveChannelIndex?: number;
  epgSummary?: string | null;
  rankedSources?: RankedStreamSource[];
  activeQualityBadge?: string;
  isEmbed?: boolean;
}

interface TimedCue {
  startMs: number;
  endMs: number;
  text: string;
}

interface PreviewSubtitleTrack {
  id: string;
  label: string;
  languageCode: string;
  providerName: string;
  isRtl: boolean;
  cues: TimedCue[];
}

const BUNDLED_ARABIC_SRT = `1
00:00:01,000 --> 00:00:05,500
مرحباً بكم في مشغل نوفا TV السينمائي

2
00:00:06,000 --> 00:00:11,000
تم تفعيل دعم الترجمة العربية بتقنية SRT مع ضبط التزامن الفوري

3
00:00:12,000 --> 00:00:18,000
يمكنك تغيير حجم الخط واللون أو تعديل التأخير الزمني من القائمة

4
00:00:19,000 --> 00:00:26,000
استمتع بتجربة مشاهدة واضحة ومصممة خصيصاً لأجهزة التلفاز`;

const BUNDLED_ENGLISH_VTT = `WEBVTT

00:00:01.000 --> 00:00:05.500
Welcome to the NOVA TV Cinema Player

00:00:06.000 --> 00:00:11.000
WebVTT and SRT subtitles support real-time sync adjustment

00:00:12.000 --> 00:00:18.000
Use your TV remote D-pad to switch audio and subtitle tracks

00:00:19.000 --> 00:00:26.000
Watch progress is automatically saved for Continue Watching`;

function parseTimestampMs(rawToken: string): number | null {
  const normalized = rawToken.trim().replace(',', '.');
  const parts = normalized.split(':');
  if (parts.length === 3) {
    const h = Number.parseInt(parts[0], 10);
    const m = Number.parseInt(parts[1], 10);
    const secParts = parts[2].split('.');
    const s = Number.parseInt(secParts[0], 10);
    const ms = Number.parseInt((secParts[1] || '0').padEnd(3, '0').slice(0, 3), 10);
    if ([h, m, s, ms].some(Number.isNaN)) return null;
    return h * 3_600_000 + m * 60_000 + s * 1_000 + ms;
  }
  if (parts.length === 2) {
    const m = Number.parseInt(parts[0], 10);
    const secParts = parts[1].split('.');
    const s = Number.parseInt(secParts[0], 10);
    const ms = Number.parseInt((secParts[1] || '0').padEnd(3, '0').slice(0, 3), 10);
    if ([m, s, ms].some(Number.isNaN)) return null;
    return m * 60_000 + s * 1_000 + ms;
  }
  return null;
}

export function parseSubtitleCues(rawContent: string): TimedCue[] {
  const cleaned = rawContent.replace(/^\uFEFF/, '').replace(/\r\n/g, '\n').replace(/\r/g, '\n');
  const isVtt = cleaned.trimStart().toUpperCase().startsWith('WEBVTT');
  const blocks = cleaned.split(/\n\s*\n/);
  const cues: TimedCue[] = [];

  for (const block of blocks) {
    const lines = block
      .split('\n')
      .map((l) => l.trimEnd())
      .filter((l) => l.trim().length > 0);
    if (lines.length === 0) continue;
    if (
      isVtt &&
      (lines[0].toUpperCase().startsWith('WEBVTT') ||
        lines[0].toUpperCase().startsWith('NOTE') ||
        lines[0].toUpperCase().startsWith('STYLE'))
    ) {
      continue;
    }

    const timingIdx = lines.findIndex((l) => l.includes('-->'));
    if (timingIdx < 0) continue;
    const timingParts = lines[timingIdx].split('-->');
    if (timingParts.length !== 2) continue;

    const startMs = parseTimestampMs(timingParts[0]);
    const endToken = timingParts[1].trim().split(/\s+/)[0] || '';
    const endMs = parseTimestampMs(endToken);
    if (startMs === null || endMs === null || endMs <= startMs) continue;

    const text = lines
      .slice(timingIdx + 1)
      .join('\n')
      .replace(/<[^>]+>/g, '')
      .trim();
    if (text) cues.push({ startMs, endMs, text });
  }

  return cues.sort((a, b) => a.startMs - b.startMs);
}

export function findActiveCueText(cues: TimedCue[], positionMs: number, syncOffsetMs: number): string {
  if (cues.length === 0) return '';
  const effectiveMs = positionMs - syncOffsetMs;
  if (effectiveMs < 0) return '';
  return cues
    .filter((c) => effectiveMs >= c.startMs && effectiveMs <= c.endMs)
    .map((c) => c.text)
    .join('\n');
}

export function formatSecDuration(sec: number): string {
  const safe = Math.max(0, Math.floor(sec));
  const h = Math.floor(safe / 3600);
  const m = Math.floor((safe % 3600) / 60);
  const s = safe % 60;
  if (h > 0) {
    return `${h}:${String(m).padStart(2, '0')}:${String(s).padStart(2, '0')}`;
  }
  return `${String(m).padStart(2, '0')}:${String(s).padStart(2, '0')}`;
}

interface PreviewVideoPlayerProps {
  request: PreviewPlayerLaunchRequest;
  preferences: PlayerSubtitlePreferences;
  onUpdatePreferences: (patch: Partial<PlayerSubtitlePreferences>) => void;
  onSaveProgress: (positionSec: number, durationSec: number, streamUrl: string) => void;
  onLiveChannelChanged?: (channel: LiveChannelQueuePreview, index: number) => void;
  onSourceActivated?: (providerId: string) => void;
  onExit: () => void;
  remoteCommandSignal?: { action: 'up' | 'down' | 'left' | 'right' | 'center' | 'back'; tick: number } | null;
}

type SidePanel = 'none' | 'audio' | 'subtitles' | 'sources' | 'channels';

export const PreviewVideoPlayer: React.FC<PreviewVideoPlayerProps> = ({
  request,
  preferences,
  onUpdatePreferences,
  onSaveProgress,
  onLiveChannelChanged,
  onSourceActivated,
  onExit,
  remoteCommandSignal,
}) => {
  const videoRef = useRef<HTMLVideoElement | null>(null);
  const hlsRef = useRef<Hls | null>(null);
  const resumeSeekRef = useRef<number>(request.initialPositionSec);
  const failoverRef = useRef<FailoverStateMachine | null>(
    !request.isLiveStream && request.rankedSources && request.rankedSources.length > 0
      ? new FailoverStateMachine(request.rankedSources, 8)
      : null
  );

  const isLiveStream = Boolean(request.isLiveStream);
  const liveQueue = request.liveChannels || [];
  const rankedSources = useMemo(() => request.rankedSources || [], [request.rankedSources]);
  const [liveChannelIdx, setLiveChannelIdx] = useState<number>(request.initialLiveChannelIndex ?? 0);
  const [playerTitle, setPlayerTitle] = useState<string>(request.title);
  const [playerSubtitle, setPlayerSubtitle] = useState<string>(request.subtitleLabel);
  const [activeQualityBadge, setActiveQualityBadge] = useState<string>(
    request.activeQualityBadge || rankedSources[0]?.qualityBadge || ''
  );
  const [epgSummary, setEpgSummary] = useState<string | null>(request.epgSummary || null);
  const [streamUrl, setStreamUrl] = useState<string>(request.streamUrl);
  const [streamUserAgent, setStreamUserAgent] = useState<string | undefined>(request.customUserAgent);
  const [streamHeaderToken, setStreamHeaderToken] = useState<string | null | undefined>(
    request.customHeaderToken ?? rankedSources[0]?.headerToken ?? null
  );
  const [forceVodProxy, setForceVodProxy] = useState<boolean>(false);
  const [customStreamInput, setCustomStreamInput] = useState<string>(request.streamUrl);
  const [reloadNonce, setReloadNonce] = useState<number>(0);
  const [interactionTick, setInteractionTick] = useState<number>(0);
  const [isPlaying, setIsPlaying] = useState<boolean>(false);
  const [isBuffering, setIsBuffering] = useState<boolean>(true);
  const [playerError, setPlayerError] = useState<string | null>(null);
  const [failoverNotice, setFailoverNotice] = useState<string | null>(null);
  const [positionSec, setPositionSec] = useState<number>(request.initialPositionSec);
  const [durationSec, setDurationSec] = useState<number>(0);
  const [controlsVisible, setControlsVisible] = useState<boolean>(true);
  const [activePanel, setActivePanel] = useState<SidePanel>('none');
  const [selectedAudioTrack, setSelectedAudioTrack] = useState<string>('الصوت الرئيسي (AAC / Stereo)');

  useEffect(() => {
    resumeSeekRef.current = request.initialPositionSec;
    failoverRef.current =
      !request.isLiveStream && request.rankedSources && request.rankedSources.length > 0
        ? new FailoverStateMachine(request.rankedSources, 8)
        : null;
    setPlayerTitle(request.title);
    setPlayerSubtitle(request.subtitleLabel);
    setEpgSummary(request.epgSummary || null);
    setLiveChannelIdx(request.initialLiveChannelIndex ?? 0);
    setPlayerError(null);
    setFailoverNotice(null);
    setForceVodProxy(false);
    setIsBuffering(true);
    setStreamUrl(request.streamUrl);
    setStreamUserAgent(request.customUserAgent);
    setStreamHeaderToken(request.customHeaderToken ?? request.rankedSources?.[0]?.headerToken ?? null);
    setCustomStreamInput(request.streamUrl);
    setActiveQualityBadge(request.activeQualityBadge || request.rankedSources?.[0]?.qualityBadge || '');
  }, [request]);

  useEffect(() => {
    if (!failoverNotice) return;
    const timer = window.setTimeout(() => setFailoverNotice(null), 5000);
    return () => window.clearTimeout(timer);
  }, [failoverNotice]);

  const bundledTracks = useMemo<PreviewSubtitleTrack[]>(
    () =>
      isLiveStream
        ? []
        : [
            {
              id: 'bundled_ar_srt',
              label: 'العربية (افتراضي)',
              languageCode: 'ar',
              providerName: 'مضمّن',
              isRtl: true,
              cues: parseSubtitleCues(BUNDLED_ARABIC_SRT),
            },
            {
              id: 'bundled_en_vtt',
              label: 'English (افتراضي)',
              languageCode: 'en',
              providerName: 'مضمّن',
              isRtl: false,
              cues: parseSubtitleCues(BUNDLED_ENGLISH_VTT),
            },
          ],
    [isLiveStream]
  );

  const [externalTracks, setExternalTracks] = useState<PreviewSubtitleTrack[]>(bundledTracks);
  const [activeSubtitleId, setActiveSubtitleId] = useState<string | null>(() =>
    isLiveStream ? null : preferences.preferArabicSubtitles ? 'bundled_ar_srt' : 'bundled_en_vtt'
  );
  const [customSubInput, setCustomSubInput] = useState<string>(request.customSubtitleUrl || '');
  const [providerStatus, setProviderStatus] = useState<string | null>(null);
  const [providerSearching, setProviderSearching] = useState<boolean>(false);

  const activeTrack = useMemo(
    () => externalTracks.find((t) => t.id === activeSubtitleId) || null,
    [externalTracks, activeSubtitleId]
  );

  const activeCueText = useMemo(() => {
    if (!activeTrack) return '';
    return findActiveCueText(
      activeTrack.cues,
      positionSec * 1000,
      preferences.subtitleSyncOffsetMs
    );
  }, [activeTrack, positionSec, preferences.subtitleSyncOffsetMs]);

  const selectLiveChannel = useCallback(
    (nextIndex: number) => {
      if (!isLiveStream || liveQueue.length === 0) return;
      const wrapped = ((nextIndex % liveQueue.length) + liveQueue.length) % liveQueue.length;
      const target = liveQueue[wrapped];
      if (!target) return;
      setLiveChannelIdx(wrapped);
      setPlayerTitle(target.name);
      setPlayerSubtitle(
        [target.categoryLabel, target.language && target.language !== 'Unspecified' ? target.language : null, target.country && target.country !== 'Global' ? target.country : null]
          .filter(Boolean)
          .join(' · ')
      );
      setEpgSummary(target.epgSummary || null);
      setPlayerError(null);
      setFailoverNotice(null);
      setForceVodProxy(false);
      setIsBuffering(true);
      setStreamUserAgent(target.userAgent || undefined);
      setStreamHeaderToken(null);
      setStreamUrl(target.streamUrl);
      setCustomStreamInput(target.streamUrl);
      setActivePanel('none');
      onLiveChannelChanged?.(target, wrapped);
    },
    [isLiveStream, liveQueue, onLiveChannelChanged]
  );

  const persistCurrentPosition = useCallback(() => {
    if (isLiveStream) return;
    const vid = videoRef.current;
    const cur = vid ? vid.currentTime : positionSec;
    const dur = vid && Number.isFinite(vid.duration) ? vid.duration : durationSec;
    onSaveProgress(cur, dur, streamUrl);
  }, [durationSec, isLiveStream, onSaveProgress, positionSec, streamUrl]);

  const attemptFailover = useCallback(
    (fallbackMessage: string): boolean => {
      if (isLiveStream) return false;
      const machine = failoverRef.current;
      if (!machine) return false;
      const currentPos = videoRef.current?.currentTime || positionSec || resumeSeekRef.current;
      const result = machine.markFailedAndAdvance(currentPos);
      if (result.action === 'next_source' && result.nextSource) {
        resumeSeekRef.current = result.preservedPositionSec;
        setFailoverNotice(result.messageAr);
        setPlayerError(null);
        setForceVodProxy(false);
        setIsBuffering(true);
        setActiveQualityBadge(result.nextSource.qualityBadge);
        setStreamUserAgent(result.nextSource.headers?.['User-Agent']);
        setStreamHeaderToken(result.nextSource.headerToken ?? null);
        setStreamUrl(result.nextSource.url);
        setCustomStreamInput(result.nextSource.url);
        onSourceActivated?.(result.nextSource.providerId);
        return true;
      }
      setFailoverNotice(null);
      setPlayerError(result.messageAr || fallbackMessage);
      return false;
    },
    [isLiveStream, onSourceActivated, positionSec]
  );

  const attemptFailoverRef = useRef(attemptFailover);
  useEffect(() => {
    attemptFailoverRef.current = attemptFailover;
  }, [attemptFailover]);

  const togglePlayPause = useCallback(() => {
    const vid = videoRef.current;
    if (!vid) return;
    if (vid.paused) {
      vid.play().catch(() => {
        if (!attemptFailover('تعذر بدء تشغيل هذا المصدر. جرّب مصدراً آخر من القائمة.')) {
          setPlayerError('تعذر بدء تشغيل هذا المصدر. جرّب مصدراً آخر من القائمة.');
        }
      });
    } else {
      vid.pause();
      persistCurrentPosition();
    }
  }, [attemptFailover, persistCurrentPosition]);

  const seekBy = useCallback(
    (deltaSec: number) => {
      if (isLiveStream) return;
      const vid = videoRef.current;
      if (!vid) return;
      const maxDur = Number.isFinite(vid.duration) && vid.duration > 0 ? vid.duration : Number.MAX_SAFE_INTEGER;
      const target = Math.max(0, Math.min(maxDur, vid.currentTime + deltaSec));
      vid.currentTime = target;
      setPositionSec(target);
      persistCurrentPosition();
    },
    [isLiveStream, persistCurrentPosition]
  );

  const handleExit = useCallback(() => {
    persistCurrentPosition();
    onExit();
  }, [onExit, persistCurrentPosition]);

  // Handle remote button presses forwarded from TvSimulator D-pad
  useEffect(() => {
    if (!remoteCommandSignal) return;
    const { action } = remoteCommandSignal;
    setControlsVisible(true);
    setInteractionTick((t) => t + 1);

    if (action === 'back') {
      if (activePanel !== 'none') setActivePanel('none');
      else if (controlsVisible) setControlsVisible(false);
      else handleExit();
      return;
    }

    if (activePanel === 'none') {
      if (action === 'center') togglePlayPause();
      else if (action === 'left') seekBy(-10);
      else if (action === 'right') seekBy(10);
      else if (action === 'up' && isLiveStream && liveQueue.length > 1) {
        selectLiveChannel(liveChannelIdx + 1);
      } else if (action === 'down' && isLiveStream && liveQueue.length > 1) {
        selectLiveChannel(liveChannelIdx - 1);
      }
    }
  }, [
    remoteCommandSignal,
    activePanel,
    controlsVisible,
    handleExit,
    togglePlayPause,
    seekBy,
    isLiveStream,
    liveQueue.length,
    liveChannelIdx,
    selectLiveChannel,
  ]);

  // Attach hls.js for Adaptive HLS / Live streams via proxy, or native <video>
  // IMPORTANT: Do NOT include attemptFailover or positionSec in dependencies —
  // otherwise every timeupdate tears down Hls and restarts from segment 0!
  useEffect(() => {
    const video = videoRef.current;
    if (!video || !streamUrl) return undefined;

    if (hlsRef.current) {
      hlsRef.current.destroy();
      hlsRef.current = null;
    }

    setPlayerError(null);
    setIsBuffering(true);

    const lower = streamUrl.toLowerCase();
    const isHlsTarget = !forceVodProxy && (lower.includes('.m3u8') || isLiveStream);
    const uaSuffix = streamUserAgent ? `&ua=${encodeURIComponent(streamUserAgent)}` : '';
    const htSuffix = streamHeaderToken ? `&ht=${encodeURIComponent(streamHeaderToken)}` : '';
    const proxyPrefix = isLiveStream ? '/api/iptv/stream' : '/api/media/stream';
    const proxiedHlsUrl = `${proxyPrefix}?url=${encodeURIComponent(streamUrl)}${uaSuffix}${htSuffix}`;
    const proxiedVodUrl = `/api/media/stream?url=${encodeURIComponent(streamUrl)}${uaSuffix}${htSuffix}`;

    if (isHlsTarget && Hls.isSupported()) {
      const hls = new Hls({
        enableWorker: true,
        lowLatencyMode: isLiveStream,
        manifestLoadingTimeOut: 14_000,
        fragLoadingTimeOut: 16_000,
      });
      hlsRef.current = hls;
      let recoveryAttempts = 0;

      hls.on(Hls.Events.MANIFEST_PARSED, () => {
        setIsBuffering(false);
        video.play().catch(() => {
          // Autoplay may require interaction
        });
      });

      hls.on(Hls.Events.ERROR, (_event, data) => {
        if (!data.fatal) return;
        // Non-HLS live/VOD streams that didn't parse as EXTM3U fall back cleanly to progressive <video> proxy
        if (
          data.details === Hls.ErrorDetails.MANIFEST_PARSING_ERROR &&
          !forceVodProxy
        ) {
          hls.destroy();
          if (hlsRef.current === hls) hlsRef.current = null;
          setForceVodProxy(true);
          return;
        }
        if (data.type === Hls.ErrorTypes.MEDIA_ERROR && recoveryAttempts < 2) {
          recoveryAttempts++;
          hls.recoverMediaError();
          return;
        }
        if (data.type === Hls.ErrorTypes.NETWORK_ERROR && recoveryAttempts < 1) {
          recoveryAttempts++;
          hls.startLoad();
          return;
        }
        setIsBuffering(false);
        setIsPlaying(false);
        if (isLiveStream) {
          setPlayerError('البث المباشر لهذه القناة متوقف مؤقتاً أو غير متاح حالياً. جرّب القناة التالية أو إعادة المحاولة.');
        } else {
          const switched = attemptFailoverRef.current(
            'تعذر تشغيل هذا البث التكيفي. لا توجد مصادر بديلة متوافقة.'
          );
          if (!switched) {
            setPlayerError('تعذر تشغيل مصدر البث التكيفي. يمكنك تجربة مصدر آخر من قائمة المصادر.');
          }
        }
      });

      hls.loadSource(proxiedHlsUrl);
      hls.attachMedia(video);

      return () => {
        hls.destroy();
        if (hlsRef.current === hls) hlsRef.current = null;
      };
    }

    if (isHlsTarget && video.canPlayType('application/vnd.apple.mpegurl')) {
      video.src = proxiedHlsUrl;
      video.load();
      video.play().catch(() => undefined);
      return undefined;
    }

    const useProxyForVod =
      forceVodProxy ||
      isLiveStream ||
      lower.startsWith('http://') ||
      Boolean(streamUserAgent) ||
      Boolean(streamHeaderToken) ||
      lower.includes('pixeldrain');
    video.src = useProxyForVod ? proxiedVodUrl : streamUrl;
    video.load();
    video.play().catch(() => undefined);
    return undefined;
  }, [streamUrl, streamUserAgent, streamHeaderToken, forceVodProxy, isLiveStream, reloadNonce]);

  // Periodically save Watch Progress while playing
  useEffect(() => {
    if (!isPlaying) return;
    const timer = window.setInterval(() => {
      persistCurrentPosition();
    }, 4000);
    return () => window.clearInterval(timer);
  }, [isPlaying, persistCurrentPosition]);

  // Auto-hide HUD after 5s of inactivity when playing and no side panel is open
  useEffect(() => {
    if (!controlsVisible || !isPlaying || activePanel !== 'none') return;
    const timer = window.setTimeout(() => setControlsVisible(false), 5000);
    return () => window.clearTimeout(timer);
  }, [controlsVisible, isPlaying, activePanel, interactionTick]);

  const attachCustomSubtitleUrl = useCallback(async (urlToLoad: string) => {
    const cleaned = urlToLoad.trim();
    if (!cleaned.startsWith('http://') && !cleaned.startsWith('https://')) {
      setProviderStatus('أدخل رابط ترجمة صحيح يبدأ بـ http:// أو https:// (.srt أو .vtt).');
      return;
    }
    setProviderStatus('جارٍ تحميل ملف الترجمة...');
    try {
      const proxiedUrl = `/api/media/stream?url=${encodeURIComponent(cleaned)}`;
      const res = await fetch(proxiedUrl);
      if (!res.ok) throw new Error(`HTTP ${res.status}`);
      const text = await res.text();
      const cues = parseSubtitleCues(text);
      const track: PreviewSubtitleTrack = {
        id: `custom_${cleaned}`,
        label: 'ترجمة خارجية (SRT/VTT)',
        languageCode: preferences.preferArabicSubtitles ? 'ar' : 'en',
        providerName: 'رابط مخصص',
        isRtl: preferences.preferArabicSubtitles,
        cues,
      };
      setExternalTracks((prev) => [track, ...prev.filter((t) => t.id !== track.id)]);
      setActiveSubtitleId(track.id);
      setProviderStatus(
        cues.length > 0 ? `تم تحميل ${cues.length} سطر ترجمة.` : 'الملف لا يحتوي على سطور ترجمة مقروءة.'
      );
    } catch {
      setProviderStatus('تعذر تحميل رابط الترجمة الخارجي.');
    }
  }, [preferences.preferArabicSubtitles]);

  // Auto-load real extracted / Stremio .vtt/.srt subtitle tracks via proxy
  useEffect(() => {
    if (isLiveStream) return undefined;
    const activeSourceSubs = rankedSources.find((s) => s.url === streamUrl)?.subtitles || [];
    const mergedSubs = [...activeSourceSubs, ...(request.subtitles || [])];
    const seen = new Set<string>();
    const uniqueSubs = mergedSubs.filter((s) => {
      if (!s?.url || seen.has(s.url)) return false;
      seen.add(s.url);
      return true;
    }).slice(0, 6);

    if (uniqueSubs.length === 0) return undefined;

    let cancelled = false;
    (async () => {
      const htSuffix = streamHeaderToken ? `&ht=${encodeURIComponent(streamHeaderToken)}` : '';
      const loaded = await Promise.all(
        uniqueSubs.map(async (sub, idx): Promise<PreviewSubtitleTrack | null> => {
          try {
            const resp = await fetch(`/api/media/stream?url=${encodeURIComponent(sub.url)}${htSuffix}`);
            if (!resp.ok) return null;
            const rawText = await resp.text();
            const cues = parseSubtitleCues(rawText);
            if (cues.length === 0) return null;
            const code = (sub.languageCode || 'und').toLowerCase();
            return {
              id: `ext_${idx}_${sub.url}`,
              label: sub.label || (code === 'ar' ? 'العربية' : code.toUpperCase()),
              languageCode: code,
              providerName: 'ترجمة تلقائية',
              isRtl: code.startsWith('ar') || /[\u0600-\u06FF]/.test(cues[0]?.text || ''),
              cues,
            };
          } catch {
            return null;
          }
        })
      );
      if (cancelled) return;
      const valid = loaded.filter((t): t is PreviewSubtitleTrack => t !== null);
      if (valid.length === 0) return;

      setExternalTracks([...valid, ...bundledTracks]);
      const preferred =
        (preferences.preferArabicSubtitles
          ? valid.find((t) => t.languageCode.startsWith('ar'))
          : null) ||
        valid.find((t) => t.languageCode.startsWith('en')) ||
        valid[0];
      if (preferred) {
        setActiveSubtitleId(preferred.id);
      }
    })();

    return () => {
      cancelled = true;
    };
  }, [isLiveStream, rankedSources, streamUrl, request.subtitles, streamHeaderToken, bundledTracks, preferences.preferArabicSubtitles]);

  useEffect(() => {
    if (request.customSubtitleUrl) {
      attachCustomSubtitleUrl(request.customSubtitleUrl);
    }
  }, [request.customSubtitleUrl, attachCustomSubtitleUrl]);

  const handleProviderSearch = async () => {
    setProviderSearching(true);
    setProviderStatus('جارٍ البحث في OpenSubtitles...');
    try {
      const params = new URLSearchParams({
        query: request.title,
        type: request.mediaType === 'tv' ? 'episode' : 'movie',
        preferArabic: String(preferences.preferArabicSubtitles),
      });
      if (request.tmdbId > 0) params.set('tmdbId', String(request.tmdbId));
      const res = await fetch(`/api/subtitles/search?${params.toString()}`);
      const data = await res.json();
      if (data.configured === false) {
        setProviderStatus('خدمة OpenSubtitles غير مفعّلة حالياً على الخادم.');
      } else if (!res.ok) {
        setProviderStatus(data.error || 'فشل البحث في OpenSubtitles.');
      } else if (!Array.isArray(data.tracks) || data.tracks.length === 0) {
        setProviderStatus('لم يتم العثور على ترجمات مطابقة في OpenSubtitles لهذا العمل.');
      } else {
        setProviderStatus(`تم العثور على ${data.tracks.length} ملف ترجمة مطابق.`);
      }
    } catch {
      setProviderStatus('تعذر الاتصال بخدمة البحث عن الترجمة.');
    } finally {
      setProviderSearching(false);
    }
  };

  const loadManualOrRankedSource = (
    nextUrl: string,
    opts?: {
      qualityBadge?: string;
      userAgent?: string;
      headerToken?: string | null;
      providerId?: string;
    }
  ) => {
    const cleaned = nextUrl.trim();
    if (!cleaned.startsWith('http://') && !cleaned.startsWith('https://')) {
      setProviderStatus('رابط البث يجب أن يبدأ بـ http:// أو https://');
      return;
    }
    const currentPos = videoRef.current?.currentTime || positionSec;
    resumeSeekRef.current = currentPos;
    setPlayerError(null);
    setFailoverNotice(null);
    setIsBuffering(true);
    setForceVodProxy(false);
    setStreamUserAgent(opts?.userAgent);
    setStreamHeaderToken(opts?.headerToken ?? null);
    if (opts?.qualityBadge) setActiveQualityBadge(opts.qualityBadge);
    if (opts?.providerId) onSourceActivated?.(opts.providerId);
    setStreamUrl(cleaned);
    setCustomStreamInput(cleaned);
    setActivePanel('none');
  };

  const progressPct = durationSec > 0 ? Math.min(100, Math.max(0, (positionSec / durationSec) * 100)) : 0;

  return (
    <div
      dir="rtl"
      className="absolute inset-0 bg-black z-40 select-none overflow-hidden"
      onMouseMove={() => {
        setControlsVisible(true);
        setInteractionTick((t) => t + 1);
      }}
      onClick={() => {
        setInteractionTick((t) => t + 1);
        if (activePanel === 'none') setControlsVisible(true);
      }}
    >
      <video
        ref={videoRef}
        autoPlay
        playsInline
        onLoadedMetadata={(e) => {
          const vid = e.currentTarget;
          if (Number.isFinite(vid.duration)) setDurationSec(vid.duration);
          const targetSeek = resumeSeekRef.current;
          if (targetSeek > 2 && targetSeek < (vid.duration || Infinity)) {
            vid.currentTime = targetSeek;
          }
          setIsBuffering(false);
          const matched = rankedSources.find((s) => s.url === streamUrl);
          if (matched) onSourceActivated?.(matched.providerId);
        }}
        onTimeUpdate={(e) => setPositionSec(e.currentTarget.currentTime)}
        onPlay={() => {
          setIsPlaying(true);
          setIsBuffering(false);
          setPlayerError(null);
        }}
        onPause={() => setIsPlaying(false)}
        onWaiting={() => setIsBuffering(true)}
        onCanPlay={() => setIsBuffering(false)}
        onError={() => {
          if (hlsRef.current) return;
          const lower = streamUrl.toLowerCase();
          const isHlsTarget = lower.includes('.m3u8');
          if (!isHlsTarget && !forceVodProxy && !lower.startsWith('http://')) {
            setForceVodProxy(true);
            setIsBuffering(true);
            return;
          }
          setIsBuffering(false);
          setIsPlaying(false);
          if (isLiveStream) {
            setPlayerError(
              'تعذر تشغيل بث هذه القناة حالياً. يمكنك الانتقال إلى القناة التالية أو إعادة المحاولة.'
            );
            return;
          }
          const switched = attemptFailoverRef.current(
            'تعذر تشغيل هذا المصدر أو صيغة الفيديو في المتصفح.'
          );
          if (!switched) {
            setPlayerError(
              'تعذر تشغيل هذا المصدر حالياً. يمكنك اختيار مصدر بديل أو المحاولة لاحقاً.'
            );
          }
        }}
        className="w-full h-full object-contain bg-black"
      />

      {/* Failover Notice Banner */}
      {failoverNotice && !playerError && (
        <div className="absolute top-20 inset-x-0 flex justify-center px-6 pointer-events-none z-20">
          <div className="px-4 py-2 rounded-xl bg-[#101329]/95 border border-[#A682FF] text-xs font-medium text-[#D8CAFF] shadow-lg">
            {failoverNotice}
          </div>
        </div>
      )}

      {/* Synchronized Arabic RTL / LTR Subtitle Overlay */}
      {activeCueText && (
        <div
          dir={activeTrack?.isRtl ? 'rtl' : 'ltr'}
          className={`absolute inset-x-10 flex justify-center pointer-events-none transition-all duration-150 ${
            controlsVisible ? 'bottom-28' : 'bottom-7'
          }`}
        >
          <div
            style={{ color: SUBTITLE_COLOR_HEX[preferences.subtitleColor] }}
            className={`px-4 py-2 rounded-lg bg-[#07070D]/85 text-center font-medium leading-relaxed whitespace-pre-line ${
              SUBTITLE_SIZE_CLASS[preferences.subtitleFontSize]
            }`}
          >
            {activeCueText}
          </div>
        </div>
      )}

      {/* Buffering Indicator */}
      {isBuffering && !playerError && (
        <div className="absolute inset-0 flex items-center justify-center pointer-events-none">
          <div className="px-5 py-2.5 rounded-xl bg-[#07070D]/85 border border-[#282D54] text-xs font-medium text-[#F4F3FA]">
            جارٍ تحميل البث...
          </div>
        </div>
      )}

      {/* Playback Error Overlay */}
      {playerError && (
        <div className="absolute inset-0 bg-[#07070D]/90 flex items-center justify-center p-6 z-20">
          <div className="max-w-lg w-full rounded-2xl bg-[#101329] border border-[#282D54] p-6 flex flex-col gap-3">
            <span className="text-[11px] font-semibold text-[#FF4FA3]">خطأ في التشغيل</span>
            <h3 className="font-display text-lg font-semibold text-[#F4F3FA]">تعذر تشغيل هذا البث</h3>
            <p className="text-xs text-[#A5A4C2] leading-relaxed">{playerError}</p>
            <div className="flex flex-wrap gap-2.5 pt-2">
              <button
                type="button"
                onClick={() => {
                  setPlayerError(null);
                  setForceVodProxy(false);
                  setIsBuffering(true);
                  setReloadNonce((n) => n + 1);
                }}
                className="inline-flex items-center gap-1.5 px-3.5 py-2 rounded-xl bg-[#7541D8] text-xs font-semibold text-white"
              >
                <RefreshCw className="w-3.5 h-3.5" />
                إعادة المحاولة
              </button>
              {isLiveStream && liveQueue.length > 1 ? (
                <button
                  type="button"
                  onClick={() => selectLiveChannel(liveChannelIdx + 1)}
                  className="inline-flex items-center gap-1.5 px-3.5 py-2 rounded-xl bg-[#171B38] border border-[#282D54] text-xs font-semibold text-[#F4F3FA]"
                >
                  <SkipForward className="w-3.5 h-3.5" />
                  القناة التالية
                </button>
              ) : (
                <button
                  type="button"
                  onClick={() => {
                    setPlayerError(null);
                    setActivePanel('sources');
                  }}
                  className="inline-flex items-center gap-1.5 px-3.5 py-2 rounded-xl bg-[#171B38] border border-[#282D54] text-xs font-semibold text-[#F4F3FA]"
                >
                  <Link2 className="w-3.5 h-3.5" />
                  تبديل المصدر
                </button>
              )}
              <button
                type="button"
                onClick={handleExit}
                className="inline-flex items-center gap-1.5 px-3.5 py-2 rounded-xl bg-[#0B0C1A] border border-[#282D54] text-xs font-semibold text-[#A5A4C2]"
              >
                <ArrowRight className="w-3.5 h-3.5" />
                رجوع
              </button>
            </div>
          </div>
        </div>
      )}

      {/* TV Player Controls HUD */}
      {controlsVisible && activePanel === 'none' && !playerError && (
        <div className="absolute inset-0 flex flex-col justify-between p-6 bg-gradient-to-b from-[#07070D]/85 via-transparent to-[#07070D]/95">
          {/* Top Metadata Bar */}
          <div className="flex items-start justify-between gap-4">
            <div className="min-w-0">
              <h3 className="font-display text-lg font-semibold text-[#F4F3FA] truncate">{playerTitle}</h3>
              <p className="text-xs text-[#D8CAFF] truncate">
                {playerSubtitle || (isLiveStream ? 'بث تلفزيوني مباشر' : 'تشغيل سينمائي مباشر')}
                {epgSummary ? ` · الآن: ${epgSummary}` : ''}
                {!isLiveStream && request.initialPositionSec >= 5
                  ? ` · استكمال من ${formatSecDuration(request.initialPositionSec)}`
                  : ''}
              </p>
            </div>
            <div className="flex items-center gap-2 shrink-0">
              {!isLiveStream && activeQualityBadge && (
                <div className="px-2.5 py-1 rounded-lg bg-[#3A1E6E] border border-[#A682FF]/60 text-[11px] font-semibold text-[#F4F3FA]">
                  {activeQualityBadge}
                </div>
              )}
              <div className="px-3 py-1 rounded-lg bg-[#171B38] border border-[#282D54] text-[11px] font-medium text-[#D8CAFF] tabular-nums">
                {isLiveStream
                  ? liveQueue.length > 0
                    ? `مباشر · قناة ${liveChannelIdx + 1}/${liveQueue.length}`
                    : 'بث مباشر'
                  : preferences.subtitleSyncOffsetMs !== 0
                    ? `تزامن ${preferences.subtitleSyncOffsetMs}ms`
                    : 'نوفا TV'}
              </div>
            </div>
          </div>

          {/* Bottom Scrubber & Actions */}
          <div className="flex flex-col gap-3">
            {isLiveStream ? (
              <div className="text-[11px] text-[#A5A4C2]">
                {epgSummary || 'بث مباشر · استخدم القناة التالية أو السابقة أو أزرار الأعلى والأسفل للتنقل'}
              </div>
            ) : (
              <div dir="ltr">
                <div
                  onClick={(e) => {
                    if (!durationSec) return;
                    const rect = e.currentTarget.getBoundingClientRect();
                    const ratio = Math.max(0, Math.min(1, (e.clientX - rect.left) / rect.width));
                    const target = ratio * durationSec;
                    if (videoRef.current) videoRef.current.currentTime = target;
                    setPositionSec(target);
                  }}
                  className="w-full h-2 rounded-full bg-[#171B38] cursor-pointer overflow-hidden"
                >
                  <div
                    style={{ width: `${progressPct}%` }}
                    className="h-full bg-[#7541D8] rounded-full transition-all duration-100"
                  />
                </div>
                <div className="flex items-center justify-between text-[11px] text-[#A5A4C2] mt-1.5 tabular-nums">
                  <span className="text-[#F4F3FA] font-medium">{formatSecDuration(positionSec)}</span>
                  <span>{durationSec > 0 ? formatSecDuration(durationSec) : 'بث متواصل'}</span>
                </div>
              </div>
            )}

            <div className="flex flex-wrap items-center justify-between gap-2">
              <div className="flex items-center gap-2">
                {isLiveStream ? (
                  <>
                    <button
                      type="button"
                      onClick={() => selectLiveChannel(liveChannelIdx - 1)}
                      disabled={liveQueue.length <= 1}
                      className="inline-flex items-center gap-1.5 px-3 py-2 rounded-xl bg-[#171B38] border border-[#282D54] hover:border-[#A682FF] text-xs font-semibold text-[#F4F3FA] disabled:opacity-50"
                    >
                      <SkipForward className="w-3.5 h-3.5" />
                      القناة السابقة
                    </button>
                    <button
                      type="button"
                      onClick={togglePlayPause}
                      className="inline-flex items-center gap-1.5 px-4 py-2 rounded-xl bg-[#7541D8] hover:bg-[#8655E3] text-xs font-semibold text-white"
                    >
                      {isPlaying ? <Pause className="w-3.5 h-3.5" /> : <Play className="w-3.5 h-3.5" />}
                      {isPlaying ? 'إيقاف مؤقت' : 'تشغيل'}
                    </button>
                    <button
                      type="button"
                      onClick={() => selectLiveChannel(liveChannelIdx + 1)}
                      disabled={liveQueue.length <= 1}
                      className="inline-flex items-center gap-1.5 px-3 py-2 rounded-xl bg-[#171B38] border border-[#282D54] hover:border-[#A682FF] text-xs font-semibold text-[#F4F3FA] disabled:opacity-50"
                    >
                      <SkipBack className="w-3.5 h-3.5" />
                      القناة التالية
                    </button>
                  </>
                ) : (
                  <>
                    <button
                      type="button"
                      onClick={() => seekBy(10)}
                      className="inline-flex items-center gap-1.5 px-3 py-2 rounded-xl bg-[#171B38] border border-[#282D54] hover:border-[#A682FF] text-xs font-semibold text-[#F4F3FA]"
                    >
                      <FastForward className="w-3.5 h-3.5" />
                      +10 ث
                    </button>
                    <button
                      type="button"
                      onClick={togglePlayPause}
                      className="inline-flex items-center gap-1.5 px-4 py-2 rounded-xl bg-[#7541D8] hover:bg-[#8655E3] text-xs font-semibold text-white"
                    >
                      {isPlaying ? <Pause className="w-3.5 h-3.5" /> : <Play className="w-3.5 h-3.5" />}
                      {isPlaying ? 'إيقاف مؤقت' : 'تشغيل'}
                    </button>
                    <button
                      type="button"
                      onClick={() => seekBy(-10)}
                      className="inline-flex items-center gap-1.5 px-3 py-2 rounded-xl bg-[#171B38] border border-[#282D54] hover:border-[#A682FF] text-xs font-semibold text-[#F4F3FA]"
                    >
                      <Rewind className="w-3.5 h-3.5" />
                      -10 ث
                    </button>
                  </>
                )}
              </div>

              <div className="flex items-center gap-2">
                {isLiveStream && liveQueue.length > 0 && (
                  <button
                    type="button"
                    onClick={() => setActivePanel('channels')}
                    className="inline-flex items-center gap-1.5 px-3 py-2 rounded-xl bg-[#171B38] border border-[#282D54] hover:border-[#A682FF] text-xs font-semibold text-[#F4F3FA]"
                  >
                    <Tv className="w-3.5 h-3.5" />
                    القنوات
                  </button>
                )}
                <button
                  type="button"
                  onClick={() => setActivePanel('audio')}
                  className="inline-flex items-center gap-1.5 px-3 py-2 rounded-xl bg-[#171B38] border border-[#282D54] hover:border-[#A682FF] text-xs font-semibold text-[#F4F3FA]"
                >
                  <AudioLines className="w-3.5 h-3.5" />
                  الصوت
                </button>
                <button
                  type="button"
                  onClick={() => setActivePanel('subtitles')}
                  className="inline-flex items-center gap-1.5 px-3 py-2 rounded-xl bg-[#171B38] border border-[#282D54] hover:border-[#A682FF] text-xs font-semibold text-[#F4F3FA]"
                >
                  <Captions className="w-3.5 h-3.5" />
                  الترجمة
                </button>
                {!isLiveStream && (
                  <button
                    type="button"
                    onClick={() => setActivePanel('sources')}
                    className="inline-flex items-center gap-1.5 px-3 py-2 rounded-xl bg-[#171B38] border border-[#282D54] hover:border-[#A682FF] text-xs font-semibold text-[#F4F3FA]"
                  >
                    <Link2 className="w-3.5 h-3.5" />
                    المصادر
                  </button>
                )}
                <button
                  type="button"
                  onClick={handleExit}
                  className="inline-flex items-center gap-1.5 px-3 py-2 rounded-xl bg-[#101329] border border-[#282D54] hover:border-[#A682FF] text-xs font-semibold text-[#A5A4C2]"
                >
                  <ArrowRight className="w-3.5 h-3.5" />
                  خروج
                </button>
              </div>
            </div>
          </div>
        </div>
      )}

      {/* Side Settings Panels (Audio / Subtitles & Sync / Ranked Sources / Live Channels) */}
      {activePanel !== 'none' && (
        <div className="absolute inset-0 bg-[#07070D]/75 flex justify-end z-30">
          <div className="w-80 sm:w-96 h-full bg-[#0B0C1A] border-r border-[#282D54] p-5 overflow-y-auto flex flex-col gap-3">
            <div className="flex items-center justify-between">
              <h4 className="font-display text-base font-semibold text-[#F4F3FA]">
                {activePanel === 'audio'
                  ? 'مسارات الصوت'
                  : activePanel === 'subtitles'
                    ? 'الترجمة والتزامن'
                    : activePanel === 'channels'
                      ? 'تبديل القناة المباشرة'
                      : 'مصادر التشغيل المتاحة'}
              </h4>
              <button
                type="button"
                onClick={() => setActivePanel('none')}
                className="p-1.5 rounded-lg bg-[#171B38] text-[#A5A4C2] hover:text-white"
              >
                <X className="w-4 h-4" />
              </button>
            </div>

            {activePanel === 'audio' && (
              <div className="flex flex-col gap-2">
                {['الصوت الرئيسي (AAC / Stereo)', 'صوت محيطي أصلي (AC3/EAC3)'].map(
                  (track) => (
                    <button
                      key={track}
                      type="button"
                      onClick={() => setSelectedAudioTrack(track)}
                      className={`w-full rounded-xl px-3.5 py-2.5 border text-right text-xs font-medium flex items-center justify-between ${
                        selectedAudioTrack === track
                          ? 'bg-[#3A1E6E] border-[#A682FF] text-white'
                          : 'bg-[#101329] border-[#282D54] text-[#F4F3FA]'
                      }`}
                    >
                      <span>{track}</span>
                      <span className="text-[10px] text-[#D8CAFF]">
                        {selectedAudioTrack === track ? 'مفعّل' : 'اختيار'}
                      </span>
                    </button>
                  )
                )}
              </div>
            )}

            {activePanel === 'subtitles' && (
              <div className="flex flex-col gap-2.5">
                <button
                  type="button"
                  onClick={() => setActiveSubtitleId(null)}
                  className={`w-full rounded-xl px-3.5 py-2 border text-right text-xs font-medium flex items-center justify-between ${
                    activeSubtitleId === null
                      ? 'bg-[#3A1E6E] border-[#A682FF] text-white'
                      : 'bg-[#101329] border-[#282D54] text-[#F4F3FA]'
                  }`}
                >
                  <span>إيقاف الترجمة</span>
                  <span className="text-[10px] text-[#D8CAFF]">{activeSubtitleId === null ? 'مفعّل' : ''}</span>
                </button>

                {externalTracks.map((track) => {
                  const selected = activeSubtitleId === track.id;
                  return (
                    <button
                      key={track.id}
                      type="button"
                      onClick={() => setActiveSubtitleId(track.id)}
                      className={`w-full rounded-xl px-3.5 py-2 border text-right text-xs font-medium flex items-center justify-between ${
                        selected
                          ? 'bg-[#3A1E6E] border-[#A682FF] text-white'
                          : 'bg-[#101329] border-[#282D54] text-[#F4F3FA]'
                      }`}
                    >
                      <span className="truncate pl-2">{track.label}</span>
                      <span className="text-[10px] text-[#D8CAFF] shrink-0">
                        {selected ? 'مفعّل' : track.providerName}
                      </span>
                    </button>
                  );
                })}

                <button
                  type="button"
                  onClick={handleProviderSearch}
                  disabled={providerSearching}
                  className="inline-flex items-center justify-center gap-2 px-3.5 py-2 rounded-xl bg-[#7541D8] hover:bg-[#8655E3] text-xs font-semibold text-white"
                >
                  <Search className="w-3.5 h-3.5" />
                  {providerSearching ? 'جارٍ البحث في OpenSubtitles...' : 'البحث عن ترجمة (OpenSubtitles)'}
                </button>

                {providerStatus && (
                  <p className="text-[11px] text-[#D8CAFF] leading-relaxed">{providerStatus}</p>
                )}

                <div className="pt-1 flex flex-col gap-1.5">
                  <span className="text-[11px] font-semibold text-[#A5A4C2]">رابط ملف ترجمة خارجي (.srt / .vtt)</span>
                  <div className="flex gap-1.5">
                    <input
                      type="text"
                      dir="ltr"
                      value={customSubInput}
                      onChange={(e) => setCustomSubInput(e.target.value)}
                      placeholder="https://.../arabic.srt"
                      className="flex-1 px-2.5 py-1.5 rounded-lg bg-[#101329] border border-[#282D54] text-xs text-[#F4F3FA] placeholder-[#707091] focus:outline-none focus:border-[#A682FF]"
                    />
                    <button
                      type="button"
                      onClick={() => attachCustomSubtitleUrl(customSubInput)}
                      className="px-3 py-1.5 rounded-lg bg-[#171B38] border border-[#282D54] text-xs font-semibold text-[#F4F3FA]"
                    >
                      تحميل
                    </button>
                  </div>
                </div>

                <div className="pt-1 flex flex-col gap-1.5">
                  <span className="text-[11px] font-semibold text-[#A5A4C2] tabular-nums">
                    تزامن الترجمة ({preferences.subtitleSyncOffsetMs} مللي ثانية)
                  </span>
                  <div className="grid grid-cols-3 gap-1.5">
                    <button
                      type="button"
                      onClick={() =>
                        onUpdatePreferences({
                          subtitleSyncOffsetMs: preferences.subtitleSyncOffsetMs - 250,
                        })
                      }
                      className="py-1.5 rounded-lg bg-[#101329] border border-[#282D54] text-xs text-[#F4F3FA]"
                    >
                      -250ms
                    </button>
                    <button
                      type="button"
                      onClick={() => onUpdatePreferences({ subtitleSyncOffsetMs: 0 })}
                      className="py-1.5 rounded-lg bg-[#101329] border border-[#282D54] text-xs text-[#F4F3FA]"
                    >
                      تصفير
                    </button>
                    <button
                      type="button"
                      onClick={() =>
                        onUpdatePreferences({
                          subtitleSyncOffsetMs: preferences.subtitleSyncOffsetMs + 250,
                        })
                      }
                      className="py-1.5 rounded-lg bg-[#101329] border border-[#282D54] text-xs text-[#F4F3FA]"
                    >
                      +250ms
                    </button>
                  </div>
                </div>

                <button
                  type="button"
                  onClick={() => {
                    const nextIdx =
                      (SUBTITLE_FONT_SIZES.indexOf(preferences.subtitleFontSize) + 1) %
                      SUBTITLE_FONT_SIZES.length;
                    onUpdatePreferences({ subtitleFontSize: SUBTITLE_FONT_SIZES[nextIdx] });
                  }}
                  className="w-full rounded-xl px-3.5 py-2 bg-[#101329] border border-[#282D54] text-right text-xs flex items-center justify-between text-[#F4F3FA]"
                >
                  <span>حجم الخط</span>
                  <span className="text-[#D8CAFF]">
                    {SUBTITLE_FONT_SIZE_AR[preferences.subtitleFontSize]}
                  </span>
                </button>

                <button
                  type="button"
                  onClick={() => {
                    const nextIdx =
                      (SUBTITLE_COLORS.indexOf(preferences.subtitleColor) + 1) % SUBTITLE_COLORS.length;
                    onUpdatePreferences({ subtitleColor: SUBTITLE_COLORS[nextIdx] });
                  }}
                  className="w-full rounded-xl px-3.5 py-2 bg-[#101329] border border-[#282D54] text-right text-xs flex items-center justify-between text-[#F4F3FA]"
                >
                  <span>لون النص</span>
                  <span className="text-[#D8CAFF]">
                    {SUBTITLE_COLOR_AR[preferences.subtitleColor]}
                  </span>
                </button>
              </div>
            )}

            {activePanel === 'sources' && (
              <div className="flex flex-col gap-2.5">
                {rankedSources.length === 0 ? (
                  <div className="rounded-xl bg-[#101329] border border-[#282D54] p-3 text-xs text-[#A5A4C2] leading-relaxed">
                    يتم التشغيل عبر المصدر المباشر الحالي. أضف إضافات Stremio أو حساب Xtream من الإعدادات لتوفير مصادر جودة متعددة وتبديل تلقائي.
                  </div>
                ) : (
                  rankedSources.map((src) => {
                    const active = streamUrl === src.url;
                    return (
                      <button
                        key={src.id}
                        type="button"
                        onClick={() =>
                          loadManualOrRankedSource(src.url, {
                            qualityBadge: src.qualityBadge,
                            userAgent: src.headers?.['User-Agent'],
                            headerToken: src.headerToken,
                            providerId: src.providerId,
                          })
                        }
                        className={`w-full rounded-xl px-3.5 py-2.5 border text-right text-xs flex flex-col gap-1 ${
                          active
                            ? 'bg-[#3A1E6E] border-[#A682FF] text-white'
                            : 'bg-[#101329] border-[#282D54] text-[#F4F3FA]'
                        }`}
                      >
                        <div className="flex items-center justify-between gap-2 w-full">
                          <span className="font-semibold truncate">{src.displayLabel}</span>
                          <span className="text-[10px] px-2 py-0.5 rounded bg-[#171B38] border border-[#282D54] text-[#D8CAFF] shrink-0">
                            {`مباشر · ${src.qualityBadge}`}
                          </span>
                        </div>
                        <span className="text-[10px] text-[#A5A4C2]">
                          {active
                            ? 'قيد التشغيل الآن'
                            : 'انقر للتبديل مع الحفاظ على موضع المشاهدة'}
                        </span>
                      </button>
                    );
                  })
                )}

                <div className="pt-2 flex flex-col gap-1.5 border-t border-[#1F2342]">
                  <span className="text-[11px] font-semibold text-[#A5A4C2]">
                    رابط بث مخصص (MP4 / HLS / DASH)
                  </span>
                  <input
                    type="text"
                    dir="ltr"
                    value={customStreamInput}
                    onChange={(e) => setCustomStreamInput(e.target.value)}
                    placeholder="https://..."
                    className="w-full px-2.5 py-2 rounded-lg bg-[#101329] border border-[#282D54] text-xs text-[#F4F3FA] placeholder-[#707091] focus:outline-none focus:border-[#A682FF]"
                  />
                  <button
                    type="button"
                    onClick={() => loadManualOrRankedSource(customStreamInput, { qualityBadge: 'مخصص' })}
                    className="w-full py-2 rounded-xl bg-[#7541D8] hover:bg-[#8655E3] text-xs font-semibold text-white"
                  >
                    تشغيل الرابط المخصص
                  </button>
                </div>
              </div>
            )}

            {activePanel === 'channels' && (
              <div className="flex flex-col gap-2">
                {liveQueue.slice(0, 60).map((ch, idx) => {
                  const selected = idx === liveChannelIdx;
                  return (
                    <button
                      key={`${idx}_${ch.channelKey}`}
                      type="button"
                      onClick={() => selectLiveChannel(idx)}
                      className={`w-full rounded-xl px-3.5 py-2.5 border text-right text-xs flex items-center justify-between ${
                        selected
                          ? 'bg-[#3A1E6E] border-[#A682FF] text-white'
                          : 'bg-[#101329] border-[#282D54] text-[#F4F3FA]'
                      }`}
                    >
                      <span className="truncate pl-2 font-medium">{ch.name}</span>
                      <span className="text-[10px] text-[#D8CAFF] shrink-0">
                        {selected ? 'يُعرض الآن' : ch.categoryLabel}
                      </span>
                    </button>
                  );
                })}
              </div>
            )}
          </div>
        </div>
      )}
    </div>
  );
};
