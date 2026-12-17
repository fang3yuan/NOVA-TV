import React, { useState } from 'react';
import {
  Check,
  Database,
  Film,
  Globe,
  Info,
  Play,
  Plus,
  Shield,
  Subtitles,
  Trash2,
  Tv,
} from 'lucide-react';
import { NovaLogo } from './NovaLogo';
import {
  PlayerSubtitlePreferences,
  SUBTITLE_COLOR_AR,
  SUBTITLE_COLORS,
  SUBTITLE_FONT_SIZE_AR,
  SUBTITLE_FONT_SIZES,
} from './PreviewVideoPlayer';
import { OPENSTREAM_STREMIO_PRESETS } from '../utils/openStreamResolver';

export type SettingsCategoryId =
  | 'metadata'
  | 'playlists'
  | 'addons'
  | 'xtream'
  | 'subtitles'
  | 'player'
  | 'cache'
  | 'language'
  | 'about';

export interface PreviewAddonEntry {
  addonUrl: string;
  id: string;
  name: string;
  version: string;
  description: string;
  isEnabled: boolean;
  types: string[];
  idPrefixes?: string[];
  resources: Array<{ name: string; types?: string[]; idPrefixes?: string[] }>;
  catalogs: Array<{ type: string; id: string; name: string }>;
}

export interface PreviewXtreamAccount {
  serverUrl: string;
  username: string;
  status: string;
  expDate: string | null;
  activeCons: number;
  maxCons: number;
  isEnabled: boolean;
}

export interface PreviewPlaylistSummary {
  sourceId: string;
  name: string;
  url: string;
  isEnabled: boolean;
  channelCount: number;
  isCustom?: boolean;
}

interface SettingsPreviewProps {
  tmdbConfigured: boolean;
  openSubtitlesConfigured: boolean;
  resolution: string;
  audioMode: string;
  autoFocusRail: boolean;
  reducedMotion: boolean;
  metadataLanguage: string;
  useAddonMetadata: boolean;
  subtitlePrefs: PlayerSubtitlePreferences;
  addons: PreviewAddonEntry[];
  xtreamAccount: PreviewXtreamAccount | null;
  playlists: PreviewPlaylistSummary[];
  cacheCounts: { favorites: number; recent: number; watchProgress: number; addons: number };
  onCycleResolution: () => void;
  onCycleAudioMode: () => void;
  onToggleAutoFocusRail: () => void;
  onToggleReducedMotion: () => void;
  onCycleMetadataLanguage: () => void;
  onToggleUseAddonMetadata: () => void;
  onUpdateSubtitlePrefs: (patch: Partial<PlayerSubtitlePreferences>) => void;
  onRefreshTmdbStatus: () => void;
  onRefreshOpenSubtitlesStatus: () => void;
  onAddAddon: (addon: PreviewAddonEntry) => void;
  onToggleAddon: (addonUrl: string) => void;
  onRemoveAddon: (addonUrl: string) => void;
  onSaveXtream: (account: PreviewXtreamAccount | null, sessionPassword?: string) => void;
  onToggleXtreamEnabled: () => void;
  onOpenLiveTv: () => void;
  onClearRecent: () => void;
  onClearWatchProgress: () => void;
  onClearAllCaches: () => void;
  openStreamEnabled: boolean;
  onToggleOpenStream: () => void;
}

const CATEGORIES: Array<{
  id: SettingsCategoryId;
  label: string;
  icon: React.ComponentType<{ className?: string }>;
}> = [
  { id: 'addons', label: 'مدير الإضافات', icon: Plus },
  { id: 'playlists', label: 'قوائم القنوات', icon: Tv },
  { id: 'xtream', label: 'حساب Xtream', icon: Shield },
  { id: 'subtitles', label: 'الترجمة', icon: Subtitles },
  { id: 'player', label: 'المشغل وجودة العرض', icon: Play },
  { id: 'metadata', label: 'البيانات والكتالوج', icon: Film },
  { id: 'language', label: 'اللغة', icon: Globe },
  { id: 'cache', label: 'سجل المشاهدة والذاكرة', icon: Database },
  { id: 'about', label: 'عن التطبيق', icon: Info },
];

export const SettingsPreview: React.FC<SettingsPreviewProps> = ({
  tmdbConfigured,
  openSubtitlesConfigured,
  resolution,
  audioMode,
  autoFocusRail,
  reducedMotion,
  metadataLanguage,
  useAddonMetadata,
  subtitlePrefs,
  addons,
  xtreamAccount,
  playlists,
  cacheCounts,
  onCycleResolution,
  onCycleAudioMode,
  onToggleAutoFocusRail,
  onToggleReducedMotion,
  onCycleMetadataLanguage,
  onToggleUseAddonMetadata,
  onUpdateSubtitlePrefs,
  onRefreshTmdbStatus,
  onRefreshOpenSubtitlesStatus,
  onAddAddon,
  onToggleAddon,
  onRemoveAddon,
  onSaveXtream,
  onToggleXtreamEnabled,
  onOpenLiveTv,
  onClearRecent,
  onClearWatchProgress,
  onClearAllCaches,
  openStreamEnabled,
  onToggleOpenStream,
}) => {
  const [section, setSection] = useState<SettingsCategoryId>('addons');

  // Addon form state
  const [addonUrlInput, setAddonUrlInput] = useState('');
  const [addonLoading, setAddonLoading] = useState(false);
  const [addonFeedback, setAddonFeedback] = useState<string | null>(null);
  const [inspectedAddon, setInspectedAddon] = useState<PreviewAddonEntry | null>(null);

  // Xtream form state
  const [xtreamServer, setXtreamServer] = useState(xtreamAccount?.serverUrl ?? '');
  const [xtreamUser, setXtreamUser] = useState(xtreamAccount?.username ?? '');
  const [xtreamPass, setXtreamPass] = useState('');
  const [xtreamLoading, setXtreamLoading] = useState(false);
  const [xtreamFeedback, setXtreamFeedback] = useState<string | null>(null);

  const [cacheFeedback, setCacheFeedback] = useState<string | null>(null);

  const installAddonByUrl = async (rawUrl: string, clearInput = false) => {
    const trimmed = rawUrl.trim();
    if (!trimmed) {
      setAddonFeedback('أدخل رابط إضافة Stremio (مثال: https://.../manifest.json).');
      return;
    }
    setAddonLoading(true);
    setAddonFeedback(null);
    try {
      const res = await fetch('/api/addons/inspect', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ url: trimmed }),
      });
      const data = await res.json();
      if (!res.ok) {
        setAddonFeedback(data.error || 'تعذر التحقق من ملف تعريف الإضافة.');
        setAddonLoading(false);
        return;
      }
      const m = data.manifest;
      onAddAddon({
        addonUrl: data.baseUrl,
        id: m.id,
        name: m.name,
        version: m.version,
        description: m.description || '',
        isEnabled: true,
        types: m.types || [],
        idPrefixes: m.idPrefixes || [],
        resources: m.resources || [],
        catalogs: m.catalogs || [],
      });
      if (clearInput) setAddonUrlInput('');
      setAddonFeedback(`تمت إضافة ${m.name} (الإصدار ${m.version}) بنجاح.`);
    } catch {
      setAddonFeedback('تعذر الاتصال بخادم الإضافة للتحقق من الرابط.');
    } finally {
      setAddonLoading(false);
    }
  };

  const handleInstallAddon = async (e: React.FormEvent) => {
    e.preventDefault();
    await installAddonByUrl(addonUrlInput, true);
  };

  const handleXtreamSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    setXtreamLoading(true);
    setXtreamFeedback(null);
    try {
      const res = await fetch('/api/xtream/auth', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({
          serverUrl: xtreamServer.trim(),
          username: xtreamUser.trim(),
          password: xtreamPass,
        }),
      });
      const data = await res.json();
      if (!res.ok) {
        setXtreamFeedback(data.error || 'فشل التحقق من بيانات حساب Xtream.');
        setXtreamLoading(false);
        return;
      }
      const info = data.accountInfo;
      onSaveXtream(
        {
          serverUrl: data.serverUrl,
          username: info.username,
          status: info.status,
          expDate: info.expDate,
          activeCons: info.activeCons,
          maxCons: info.maxCons,
          isEnabled: true,
        },
        xtreamPass
      );
      setXtreamPass('');
      setXtreamFeedback(`تم الاتصال بالحساب ${info.username} بنجاح.`);
    } catch {
      setXtreamFeedback('تعذر الاتصال بخادم Xtream المحدد.');
    } finally {
      setXtreamLoading(false);
    }
  };

  return (
    <div dir="rtl" className="grid grid-cols-1 md:grid-cols-[210px_1fr] gap-5 items-start">
      {/* Category Rail */}
      <div className="flex flex-col gap-1.5">
        <div className="pb-1">
          <h2 className="font-display text-xl font-semibold text-[#F4F3FA]">الإعدادات</h2>
          <p className="text-[11px] text-[#A5A4C2]">المصادر، المشغل، واللغة</p>
        </div>
        {CATEGORIES.map((cat) => {
          const IconComp = cat.icon;
          const active = section === cat.id;
          return (
            <button
              key={cat.id}
              type="button"
              onClick={() => setSection(cat.id)}
              className={`w-full flex items-center gap-2.5 px-3 py-2 rounded-xl border text-xs font-medium text-right transition-colors ${
                active
                  ? 'bg-[#3A1E6E] border-[#A682FF] text-[#F4F3FA]'
                  : 'bg-[#101329] border-[#282D54] text-[#A5A4C2] hover:text-[#F4F3FA]'
              }`}
            >
              <IconComp className="w-3.5 h-3.5 shrink-0" />
              <span className="truncate">{cat.label}</span>
            </button>
          );
        })}
      </div>

      {/* Settings Content */}
      <div className="flex flex-col gap-3">
        {section === 'metadata' && (
          <>
            <SettingRow
              title="قاعدة بيانات الأفلام والمسلسلات (TMDB)"
              subtitle="تزويد البوسترات، التقييمات، طاقم العمل، وتفاصيل الحلقات"
              value={tmdbConfigured ? 'متصل' : 'غير مفعّل'}
              onClick={onRefreshTmdbStatus}
            />
            <SettingToggle
              title="الاستفادة من بيانات إضافات Stremio"
              subtitle="السماح للإضافات المفعّلة بتكملة تفاصيل الأعمال عند توفرها"
              checked={useAddonMetadata}
              onClick={onToggleUseAddonMetadata}
            />
            <SettingRow
              title="لغة عرض البيانات والوصف"
              subtitle="اللغة المفضلة لعناوين وقصص الأفلام والمسلسلات"
              value={metadataLanguage}
              onClick={onCycleMetadataLanguage}
            />
          </>
        )}

        {section === 'playlists' && (
          <div className="flex flex-col gap-3">
            <div className="rounded-xl bg-[#101329] border border-[#282D54] p-4 flex items-center justify-between gap-3">
              <div>
                <div className="text-xs font-semibold text-[#F4F3FA]">قوائم البث التلفزيوني المباشر</div>
                <div className="text-[11px] text-[#A5A4C2] mt-0.5 tabular-nums">
                  {playlists.length} قائمة مفعّلة في قسم البث المباشر
                </div>
              </div>
              <button
                type="button"
                onClick={onOpenLiveTv}
                className="px-3.5 py-2 rounded-xl bg-[#7541D8] hover:bg-[#8655E3] text-xs font-semibold text-white whitespace-nowrap shrink-0"
              >
                إدارة من البث المباشر
              </button>
            </div>
            {playlists.length === 0 ? (
              <div className="rounded-xl bg-[#101329] border border-[#282D54] p-4 text-xs text-[#A5A4C2]">
                لا توجد قوائم قنوات مفعّلة بعد. افتح قسم البث المباشر لتحميل القنوات العربية والأقسام أو إضافة رابط M3U خاص بك.
              </div>
            ) : (
              playlists.map((pl) => (
                <div
                  key={pl.sourceId}
                  className="rounded-xl bg-[#101329] border border-[#282D54] px-4 py-3 flex items-center justify-between gap-3"
                >
                  <div className="min-w-0">
                    <div className="text-xs font-semibold text-[#F4F3FA] truncate">{pl.name}</div>
                    <div className="text-[11px] text-[#A5A4C2] truncate tabular-nums">
                      {pl.channelCount} قناة · {pl.isCustom ? 'رابط مخصص' : 'دليل قنوات عام'}
                    </div>
                  </div>
                  <span className="text-[11px] font-medium text-[#D8CAFF] whitespace-nowrap">
                    {pl.isEnabled ? 'مفعّلة' : 'معطّلة'}
                  </span>
                </div>
              ))
            )}
          </div>
        )}

        {section === 'addons' && (
          <div className="flex flex-col gap-3">
            <SettingToggle
              title="محرك OpenStream التلقائي للأفلام والمسلسلات"
              subtitle="تفعيل الفحص المتوازي لمصادر OpenStream المباشرة واستخراج المشغلات والسيرفرات السحابية عند الضغط على تشغيل"
              checked={openStreamEnabled}
              onClick={onToggleOpenStream}
            />

            <div className="rounded-xl bg-[#101329] border border-[#282D54] p-4 flex flex-col gap-2.5">
              <div className="text-xs font-semibold text-[#F4F3FA]">
                إضافات OpenStream الموصى بها (تثبيت بنقرة واحدة)
              </div>
              <div className="grid grid-cols-1 sm:grid-cols-2 gap-2">
                {OPENSTREAM_STREMIO_PRESETS.map((preset) => {
                  const normalizedUrl = preset.manifestUrl.replace(/\/manifest\.json$/i, '').replace(/\/+$/, '');
                  const installed = addons.some(
                    (a) => a.addonUrl.replace(/\/+$/, '') === normalizedUrl
                  );
                  return (
                    <div
                      key={preset.id}
                      className="rounded-lg bg-[#0B0C1A] border border-[#282D54] px-3 py-2.5 flex items-center justify-between gap-2"
                    >
                      <div className="min-w-0">
                        <div className="text-xs font-semibold text-[#F4F3FA] truncate">
                          {preset.name}
                        </div>
                        <div className="text-[10px] text-[#A5A4C2] truncate">
                          {preset.descriptionAr}
                        </div>
                      </div>
                      <button
                        type="button"
                        disabled={installed || addonLoading}
                        onClick={() => installAddonByUrl(preset.manifestUrl, false)}
                        className="px-2.5 py-1 rounded-lg bg-[#7541D8] hover:bg-[#8655E3] disabled:bg-[#171B38] disabled:text-[#D8CAFF] text-[11px] font-semibold text-white shrink-0"
                      >
                        {installed ? 'مثبتة' : 'تثبيت'}
                      </button>
                    </div>
                  );
                })}
              </div>
            </div>

            <form
              onSubmit={handleInstallAddon}
              className="rounded-xl bg-[#101329] border border-[#282D54] p-4 flex flex-col gap-2.5"
            >
              <div className="text-xs font-semibold text-[#F4F3FA]">
                إضافة مصدر بث متوافق مع بروتوكول Stremio
              </div>
              <div className="text-[11px] text-[#A5A4C2]">
                يتحقق تلقائياً من ملف التعريف <span className="font-mono text-[#D8CAFF]">/manifest.json</span> لدمج مصادر التشغيل والكتالوج والترجمات في محرك التشغيل التلقائي.
              </div>
              <div className="flex gap-2">
                <input
                  type="url"
                  dir="ltr"
                  value={addonUrlInput}
                  onChange={(e) => setAddonUrlInput(e.target.value)}
                  placeholder="https://example-addon.org/manifest.json"
                  className="flex-1 px-3 py-2 rounded-lg bg-[#0B0C1A] border border-[#282D54] text-xs text-[#F4F3FA] placeholder-[#707091] focus:outline-none focus:border-[#A682FF]"
                />
                <button
                  type="submit"
                  disabled={addonLoading}
                  className="px-3.5 py-2 rounded-lg bg-[#7541D8] hover:bg-[#8655E3] disabled:opacity-60 text-xs font-semibold text-white whitespace-nowrap shrink-0"
                >
                  {addonLoading ? 'جارٍ التحقق...' : 'فحص وإضافة'}
                </button>
              </div>
              {addonFeedback && (
                <div className="text-[11px] text-[#D8CAFF] bg-[#0B0C1A] border border-[#282D54] rounded-lg px-3 py-2">
                  {addonFeedback}
                </div>
              )}
            </form>

            {addons.length === 0 ? (
              <div className="rounded-xl bg-[#101329] border border-[#282D54] p-4 text-xs text-[#A5A4C2]">
                لا توجد إضافات مخصصة مضافة يدوياً بعد. يمكنك تثبيت أحد مصادر OpenStream أعلاه أو الاعتماد على محرك OpenStream التلقائي المفعّل.
              </div>
            ) : (
              addons.map((addon) => (
                <div
                  key={addon.addonUrl}
                  className="rounded-xl bg-[#101329] border border-[#282D54] p-4 flex flex-col gap-2.5"
                >
                  <div className="flex items-start justify-between gap-3">
                    <div className="min-w-0">
                      <div className="text-xs font-semibold text-[#F4F3FA]">
                        {addon.name} <span className="text-[#A5A4C2] font-mono">v{addon.version}</span>
                      </div>
                      <div className="text-[11px] text-[#D8CAFF] mt-0.5">
                        الموارد: {addon.resources.map((r) => r.name).join('، ')}
                        {addon.catalogs.length > 0 ? ` · ${addon.catalogs.length} كتالوج` : ''}
                      </div>
                      <div dir="ltr" className="text-[10px] text-[#707091] truncate mt-0.5 text-right">{addon.addonUrl}</div>
                    </div>
                    <span className="text-[11px] font-semibold text-[#A682FF] whitespace-nowrap">
                      {addon.isEnabled ? 'مفعّلة' : 'معطّلة'}
                    </span>
                  </div>
                  <div className="flex flex-wrap gap-2">
                    <button
                      type="button"
                      onClick={() => onToggleAddon(addon.addonUrl)}
                      className="px-3 py-1.5 rounded-lg bg-[#171B38] border border-[#282D54] text-[11px] font-medium text-[#F4F3FA]"
                    >
                      {addon.isEnabled ? 'تعطيل' : 'تفعيل'}
                    </button>
                    <button
                      type="button"
                      onClick={() => setInspectedAddon(addon)}
                      className="px-3 py-1.5 rounded-lg bg-[#171B38] border border-[#282D54] text-[11px] font-medium text-[#F4F3FA]"
                    >
                      تفاصيل الإضافة
                    </button>
                    <button
                      type="button"
                      onClick={() => onRemoveAddon(addon.addonUrl)}
                      className="px-3 py-1.5 rounded-lg bg-[#171B38] border border-[#282D54] text-[11px] font-medium text-[#A5A4C2] hover:text-white inline-flex items-center gap-1"
                    >
                      <Trash2 className="w-3 h-3" />
                      حذف
                    </button>
                  </div>
                </div>
              ))
            )}

            {inspectedAddon && (
              <div className="rounded-xl bg-[#0B0C1A] border border-[#A682FF] p-4 flex flex-col gap-1.5 text-[11px]">
                <div className="flex items-center justify-between">
                  <span className="font-semibold text-[#F4F3FA]">
                    تفاصيل الإضافة · {inspectedAddon.id}
                  </span>
                  <button
                    type="button"
                    onClick={() => setInspectedAddon(null)}
                    className="text-[#D8CAFF] font-semibold"
                  >
                    إغلاق
                  </button>
                </div>
                {inspectedAddon.description && (
                  <p className="text-[#A5A4C2]">{inspectedAddon.description}</p>
                )}
                <div className="text-[#D8CAFF]">
                  الأنواع المدعومة: {inspectedAddon.types.join('، ') || 'غير محدد'}
                </div>
                <div className="text-[#A5A4C2]">
                  الكتالوجات:{' '}
                  {inspectedAddon.catalogs.map((c) => `${c.name} (${c.type})`).join('، ') || 'لا يوجد'}
                </div>
              </div>
            )}
          </div>
        )}

        {section === 'xtream' && (
          <div className="flex flex-col gap-3">
            {xtreamAccount && (
              <div className="rounded-xl bg-[#101329] border border-[#A682FF]/50 p-4 flex items-center justify-between gap-3">
                <div>
                  <div className="text-xs font-semibold text-[#F4F3FA]" dir="ltr">
                    {xtreamAccount.username} @ {xtreamAccount.serverUrl}
                  </div>
                  <div className="text-[11px] text-[#D8CAFF] mt-0.5 tabular-nums">
                    الحالة: {xtreamAccount.status} · الاتصالات: {xtreamAccount.activeCons}/
                    {xtreamAccount.maxCons}
                  </div>
                </div>
                <div className="flex items-center gap-2">
                  <button
                    type="button"
                    onClick={onToggleXtreamEnabled}
                    className="px-3 py-1.5 rounded-lg bg-[#171B38] border border-[#282D54] text-[11px] font-medium text-[#F4F3FA]"
                  >
                    {xtreamAccount.isEnabled ? 'تعطيل' : 'تفعيل'}
                  </button>
                  <button
                    type="button"
                    onClick={() => {
                      onSaveXtream(null);
                      setXtreamFeedback('تم مسح بيانات حساب Xtream.');
                    }}
                    className="px-3 py-1.5 rounded-lg bg-[#171B38] border border-[#282D54] text-[11px] font-medium text-[#A5A4C2]"
                  >
                    مسح
                  </button>
                </div>
              </div>
            )}

            <form
              onSubmit={handleXtreamSubmit}
              className="rounded-xl bg-[#101329] border border-[#282D54] p-4 flex flex-col gap-2.5"
            >
              <div className="text-xs font-semibold text-[#F4F3FA]">
                بيانات اشتراك Xtream Codes
              </div>
              <div className="text-[11px] text-[#A5A4C2]">
                اربط حساب Xtream المصرح به لتصفح مكتبة الأفلام والمسلسلات والوصول السريع لمصادر التشغيل المباشرة.
              </div>
              <input
                type="url"
                dir="ltr"
                value={xtreamServer}
                onChange={(e) => setXtreamServer(e.target.value)}
                placeholder="https://provider.example.com"
                className="w-full px-3 py-2 rounded-lg bg-[#0B0C1A] border border-[#282D54] text-xs text-[#F4F3FA] placeholder-[#707091] focus:outline-none focus:border-[#A682FF]"
              />
              <div className="grid grid-cols-1 sm:grid-cols-2 gap-2">
                <input
                  type="text"
                  dir="ltr"
                  value={xtreamUser}
                  onChange={(e) => setXtreamUser(e.target.value)}
                  placeholder="اسم المستخدم"
                  className="px-3 py-2 rounded-lg bg-[#0B0C1A] border border-[#282D54] text-xs text-[#F4F3FA] placeholder-[#707091] focus:outline-none focus:border-[#A682FF]"
                />
                <input
                  type="password"
                  dir="ltr"
                  value={xtreamPass}
                  onChange={(e) => setXtreamPass(e.target.value)}
                  placeholder="كلمة المرور"
                  className="px-3 py-2 rounded-lg bg-[#0B0C1A] border border-[#282D54] text-xs text-[#F4F3FA] placeholder-[#707091] focus:outline-none focus:border-[#A682FF]"
                />
              </div>
              <div className="flex items-center gap-2">
                <button
                  type="submit"
                  disabled={xtreamLoading}
                  className="px-4 py-2 rounded-lg bg-[#7541D8] hover:bg-[#8655E3] disabled:opacity-60 text-xs font-semibold text-white"
                >
                  {xtreamLoading ? 'جارٍ التحقق...' : 'تحقق واتصال'}
                </button>
              </div>
              {xtreamFeedback && (
                <div className="text-[11px] text-[#D8CAFF] bg-[#0B0C1A] border border-[#282D54] rounded-lg px-3 py-2">
                  {xtreamFeedback}
                </div>
              )}
            </form>
          </div>
        )}

        {section === 'subtitles' && (
          <>
            <SettingToggle
              title="تفضيل الترجمة العربية تلقائياً"
              subtitle="إعطاء الأولوية لمسارات الترجمة العربية (RTL) عند بدء التشغيل"
              checked={subtitlePrefs.preferArabicSubtitles}
              onClick={() =>
                onUpdateSubtitlePrefs({
                  preferArabicSubtitles: !subtitlePrefs.preferArabicSubtitles,
                })
              }
            />
            <SettingRow
              title="حجم خط الترجمة"
              subtitle="تغيير حجم عرض الترجمة على شاشة التلفاز"
              value={SUBTITLE_FONT_SIZE_AR[subtitlePrefs.subtitleFontSize]}
              onClick={() => {
                const next =
                  (SUBTITLE_FONT_SIZES.indexOf(subtitlePrefs.subtitleFontSize) + 1) %
                  SUBTITLE_FONT_SIZES.length;
                onUpdateSubtitlePrefs({ subtitleFontSize: SUBTITLE_FONT_SIZES[next] });
              }}
            />
            <SettingRow
              title="لون خط الترجمة"
              subtitle="اختيار اللون المريح للعين أثناء المشاهدة الليلية"
              value={SUBTITLE_COLOR_AR[subtitlePrefs.subtitleColor]}
              onClick={() => {
                const next =
                  (SUBTITLE_COLORS.indexOf(subtitlePrefs.subtitleColor) + 1) %
                  SUBTITLE_COLORS.length;
                onUpdateSubtitlePrefs({ subtitleColor: SUBTITLE_COLORS[next] });
              }}
            />
            <div className="w-full rounded-xl px-4 py-3 border border-[#282D54] bg-[#101329] flex items-center justify-between gap-3">
              <div>
                <div className="text-xs font-semibold text-[#F4F3FA]">توقيت ومزامنة الترجمة</div>
                <div className="text-[11px] text-[#A5A4C2] mt-0.5 tabular-nums">
                  الإزاحة الحالية: {subtitlePrefs.subtitleSyncOffsetMs} مللي ثانية
                </div>
              </div>
              <div className="flex items-center gap-2">
                <button
                  type="button"
                  onClick={() =>
                    onUpdateSubtitlePrefs({
                      subtitleSyncOffsetMs: subtitlePrefs.subtitleSyncOffsetMs - 250,
                    })
                  }
                  className="px-2.5 py-1.5 rounded-lg bg-[#171B38] border border-[#282D54] text-[11px] font-semibold text-[#F4F3FA]"
                >
                  -250ms
                </button>
                <button
                  type="button"
                  onClick={() => onUpdateSubtitlePrefs({ subtitleSyncOffsetMs: 0 })}
                  className="px-2.5 py-1.5 rounded-lg bg-[#171B38] border border-[#282D54] text-[11px] font-semibold text-[#F4F3FA]"
                >
                  تصفير
                </button>
                <button
                  type="button"
                  onClick={() =>
                    onUpdateSubtitlePrefs({
                      subtitleSyncOffsetMs: subtitlePrefs.subtitleSyncOffsetMs + 250,
                    })
                  }
                  className="px-2.5 py-1.5 rounded-lg bg-[#171B38] border border-[#282D54] text-[11px] font-semibold text-[#F4F3FA]"
                >
                  +250ms
                </button>
              </div>
            </div>
            <SettingRow
              title="مزود الترجمات OpenSubtitles"
              subtitle="البحث التلقائي عن ملفات الترجمة للأفلام والحلقات"
              value={openSubtitlesConfigured ? 'متصل' : 'غير مفعّل'}
              onClick={onRefreshOpenSubtitlesStatus}
            />
          </>
        )}

        {section === 'player' && (
          <>
            <SettingRow
              title="دقة التشغيل المفضلة"
              subtitle="أولوية محرك البحث التلقائي عند اختيار أعلى جودة متوافقة"
              value={resolution}
              onClick={onCycleResolution}
            />
            <SettingRow
              title="وضع إخراج الصوت"
              subtitle="تمرير الصوت المحيطي أو ستيريو قياسي"
              value={audioMode}
              onClick={onCycleAudioMode}
            />
            <SettingToggle
              title="التركيز التلقائي على القائمة الجانبية"
              subtitle="وضع المؤشر على قائمة التنقل عند فتح التطبيق"
              checked={autoFocusRail}
              onClick={onToggleAutoFocusRail}
            />
            <SettingToggle
              title="تقليل حركات الواجهة"
              subtitle="تقليل تأثيرات التكبير والانتقال لسرعة استجابة أكبر"
              checked={reducedMotion}
              onClick={onToggleReducedMotion}
            />
          </>
        )}

        {section === 'cache' && (
          <div className="flex flex-col gap-3">
            {cacheFeedback && (
              <div className="text-[11px] text-[#D8CAFF] bg-[#101329] border border-[#A682FF] rounded-xl px-4 py-2.5">
                {cacheFeedback}
              </div>
            )}
            <SettingRow
              title="مسح سجل المشاهدات الأخيرة"
              subtitle={`العناصر المحفوظة: ${cacheCounts.recent} · الإضافات: ${cacheCounts.addons}`}
              value="مسح السجل"
              onClick={() => {
                onClearRecent();
                setCacheFeedback('تم مسح سجل المشاهدات الأخيرة.');
              }}
            />
            <SettingRow
              title="مسح قائمة متابعة المشاهدة"
              subtitle={`نقاط الاستكمال المحفوظة: ${cacheCounts.watchProgress}`}
              value="مسح القائمة"
              onClick={() => {
                onClearWatchProgress();
                setCacheFeedback('تم مسح تقدم المشاهدة.');
              }}
            />
            <SettingRow
              title="مسح جميع البيانات المؤقتة"
              subtitle={`يحذف السجل والتقدم المؤقت (${cacheCounts.recent + cacheCounts.watchProgress} عنصر) مع الإبقاء على الإضافات و Xtream`}
              value="مسح الكل"
              onClick={() => {
                onClearAllCaches();
                setCacheFeedback('تم تنظيف جميع البيانات المؤقتة بنجاح.');
              }}
            />
          </div>
        )}

        {section === 'language' && (
          <>
            <SettingRow
              title="لغة الأفلام والمسلسلات"
              subtitle="اللغة المستخدمة عند جلب أسماء وقصص الأعمال"
              value={metadataLanguage}
              onClick={onCycleMetadataLanguage}
            />
            <SettingToggle
              title="أولوية الترجمة العربية (RTL)"
              subtitle="اختيار الترجمة العربية تلقائياً عند توفرها للأفلام والحلقات"
              checked={subtitlePrefs.preferArabicSubtitles}
              onClick={() =>
                onUpdateSubtitlePrefs({
                  preferArabicSubtitles: !subtitlePrefs.preferArabicSubtitles,
                })
              }
            />
          </>
        )}

        {section === 'about' && (
          <div className="rounded-xl bg-[#101329] border border-[#282D54] p-5 flex flex-col gap-3">
            <NovaLogo />
            <div className="text-sm font-semibold text-[#F4F3FA]">
              نوفا TV — منصة البث والوسائط الذكية
            </div>
            <p className="text-xs text-[#A5A4C2] leading-relaxed">
              تطبيق متكامل لأجهزة التلفاز يدعم التشغيل التلقائي لأعلى جودة متوافقة، تبديل المصادر الفوري عند التعطل، البث التلفزيوني المباشر بأولوية القنوات العربية في كل قسم، الترجمة العربية الفورية، وإضافات Stremio و Xtream Codes.
            </p>
          </div>
        )}
      </div>
    </div>
  );
};

const SettingRow: React.FC<{
  title: string;
  subtitle: string;
  value: string;
  onClick: () => void;
}> = ({ title, subtitle, value, onClick }) => (
  <button
    type="button"
    onClick={onClick}
    className="w-full rounded-xl px-4 py-3 border border-[#282D54] bg-[#101329] hover:border-[#A682FF] flex items-center justify-between gap-3 text-right transition-colors"
  >
    <div className="min-w-0">
      <div className="text-xs font-semibold text-[#F4F3FA]">{title}</div>
      <div className="text-[11px] text-[#A5A4C2] mt-0.5">{subtitle}</div>
    </div>
    <span className="text-xs font-semibold text-[#D8CAFF] whitespace-nowrap shrink-0">{value}</span>
  </button>
);

const SettingToggle: React.FC<{
  title: string;
  subtitle: string;
  checked: boolean;
  onClick: () => void;
}> = ({ title, subtitle, checked, onClick }) => (
  <button
    type="button"
    onClick={onClick}
    className="w-full rounded-xl px-4 py-3 border border-[#282D54] bg-[#101329] hover:border-[#A682FF] flex items-center justify-between gap-3 text-right transition-colors"
  >
    <div className="min-w-0">
      <div className="text-xs font-semibold text-[#F4F3FA]">{title}</div>
      <div className="text-[11px] text-[#A5A4C2] mt-0.5">{subtitle}</div>
    </div>
    <div
      className={`w-10 h-5 rounded-full p-0.5 flex items-center shrink-0 ${
        checked ? 'bg-[#7541D8] justify-end' : 'bg-[#0B0C1A] justify-start'
      }`}
    >
      <div className="w-4 h-4 rounded-full bg-[#F4F3FA] flex items-center justify-center">
        {checked && <Check className="w-2.5 h-2.5 text-[#7541D8]" />}
      </div>
    </div>
  </button>
);
