import test from 'node:test';
import assert from 'node:assert/strict';
import {
  FailoverStateMachine,
  buildCanonicalIds,
  isArabicChannelPreview,
  parseStreamMetadata,
  rankStreamSources,
  resolveSourcesConcurrently,
  sortChannelsArabicFirst,
  type RawStreamCandidate,
} from './findAndPlay';

test('buildCanonicalIds generates exact movie and episode identifiers without series fallback', () => {
  assert.deepEqual(
    buildCanonicalIds({
      mediaType: 'movie',
      tmdbId: 550,
      imdbId: 'tt0137523',
      title: 'Fight Club',
    }),
    ['tt0137523', 'tmdb:550'],
  );

  assert.deepEqual(
    buildCanonicalIds({
      mediaType: 'tv',
      tmdbId: 1396,
      imdbId: 'tt0903747',
      title: 'Breaking Bad',
      seasonNumber: 2,
      episodeNumber: 7,
    }),
    ['tt0903747:2:7', 'tmdb:1396:2:7'],
  );

  // Never fall back to generic series ID when season or episode is missing/invalid
  assert.deepEqual(
    buildCanonicalIds({
      mediaType: 'tv',
      tmdbId: 1396,
      imdbId: 'tt0903747',
      title: 'Breaking Bad',
    }),
    [],
  );
  assert.deepEqual(
    buildCanonicalIds({
      mediaType: 'tv',
      tmdbId: 1396,
      imdbId: 'tt0903747',
      title: 'Breaking Bad',
      seasonNumber: 1,
      episodeNumber: 0,
    }),
    [],
  );
});

test('parseStreamMetadata detects 4K/1080p/720p/480p, codecs, HDR, and adaptive ABR playlists', () => {
  const uhd = parseStreamMetadata({
    providerId: 'addon_1',
    providerName: 'Addon 1',
    url: 'https://cdn.example.com/movie/2160p_hevc.mkv',
    title: '4K UHD Dolby Vision HEVC',
  });
  assert.equal(uhd.resolution, '4K');
  assert.equal(uhd.codec, 'HEVC');
  assert.equal(uhd.hdrFormat, 'Dolby Vision');
  assert.equal(uhd.isAdaptive, false);
  assert.equal(uhd.isDirectPlayable, true);

  const adaptive = parseStreamMetadata({
    providerId: 'xtream_1',
    providerName: 'Xtream',
    url: 'https://cdn.example.com/hls/master.m3u8',
    title: 'Adaptive Master',
  });
  assert.equal(adaptive.isAdaptive, true);
  assert.equal(adaptive.isDirectPlayable, true);
  assert.equal(adaptive.resolution, '1080p');

  const magnet = parseStreamMetadata({
    providerId: 'p2p',
    providerName: 'Magnet',
    url: 'magnet:?xt=urn:btih:12345',
    title: '1080p',
  });
  assert.equal(magnet.isDirectPlayable, false);
});

test('rankStreamSources prefers highest compatible quality (4K > 1080p > 720p > 480p) and deduplicates adaptive master URLs', () => {
  const candidates: RawStreamCandidate[] = [
    {
      providerId: 'p480',
      providerName: 'Mirror SD',
      url: 'https://cdn.example.com/v_480.mp4',
      title: '480p x264',
    },
    {
      providerId: 'p720',
      providerName: 'Mirror HD',
      url: 'https://cdn.example.com/v_720.mp4',
      title: '720p x264',
    },
    {
      providerId: 'p1080',
      providerName: 'Mirror FHD',
      url: 'https://cdn.example.com/v_1080.mp4',
      title: '1080p H264',
    },
    {
      providerId: 'p4k',
      providerName: 'Mirror UHD',
      url: 'https://cdn.example.com/v_2160.m3u8',
      title: '2160p 4K HEVC HDR10',
    },
    {
      providerId: 'p4k_dup',
      providerName: 'Duplicate Adaptive',
      url: 'https://cdn.example.com/v_2160.m3u8',
      title: '4K ABR Variant',
    },
    {
      providerId: 'unplayable',
      providerName: 'Dead',
      url: 'https://cdn.example.com/dead.mp4',
      isAvailable: false,
      title: '4K Unavailable',
    },
  ];

  const ranked = rankStreamSources(candidates, {
    supports4k: true,
    prefer4k: true,
    supportsHevc: true,
    supportsHdr: true,
    preferHdr: true,
  });

  // Duplicate master URL collapsed into a single adaptive entry + unavailable filtered out
  assert.equal(ranked.length, 4);
  assert.deepEqual(
    ranked.map((r) => r.resolution),
    ['4K', '1080p', '720p', '480p'],
  );
  assert.equal(ranked[0].isAdaptive, true);
});

test('resolveSourcesConcurrently isolates provider failures and never returns sample fallback when empty', async () => {
  const { rankedSources, providerErrors } = await resolveSourcesConcurrently([
    {
      providerId: 'broken',
      providerName: 'Broken Addon',
      fetch: async () => {
        throw new Error('503 Service Unavailable');
      },
    },
    {
      providerId: 'healthy',
      providerName: 'Healthy Addon',
      fetch: async () => [
        {
          providerId: 'healthy',
          providerName: 'Healthy Addon',
          url: 'https://cdn.example.com/movie_1080p.m3u8',
          title: '1080p HLS',
        },
      ],
    },
  ]);

  assert.equal(providerErrors.length, 1);
  assert.equal(providerErrors[0].providerId, 'broken');
  assert.equal(rankedSources.length, 1);
  assert.equal(rankedSources[0].url, 'https://cdn.example.com/movie_1080p.m3u8');

  // Empty result must stay empty — never substitute a sample video
  const empty = await resolveSourcesConcurrently([
    {
      providerId: 'empty',
      providerName: 'Empty Addon',
      fetch: async () => [],
    },
  ]);
  assert.equal(empty.rankedSources.length, 0);
});

test('FailoverStateMachine marks failed sources, preserves position, prevents infinite loops, and exhausts cleanly', () => {
  const ranked = rankStreamSources([
    { providerId: 's1', providerName: 'Source 1', url: 'https://cdn.example.com/a_4k.m3u8', title: '2160p' },
    { providerId: 's2', providerName: 'Source 2', url: 'https://cdn.example.com/b_1080.mp4', title: '1080p' },
    { providerId: 's3', providerName: 'Source 3', url: 'https://cdn.example.com/c_720.mp4', title: '720p' },
  ]);

  const machine = new FailoverStateMachine(ranked, 8);
  assert.equal(machine.currentSource?.url, 'https://cdn.example.com/a_4k.m3u8');

  const step1 = machine.markFailedAndAdvance(142);
  assert.equal(step1.action, 'next_source');
  assert.equal(step1.nextSource?.url, 'https://cdn.example.com/b_1080.mp4');
  assert.equal(step1.preservedPositionSec, 142);
  assert.deepEqual(step1.failedUrls, ['https://cdn.example.com/a_4k.m3u8']);

  const step2 = machine.markFailedAndAdvance(142);
  assert.equal(step2.action, 'next_source');
  assert.equal(step2.nextSource?.url, 'https://cdn.example.com/c_720.mp4');
  assert.equal(step2.preservedPositionSec, 142);

  // All sources exhausted on 3rd failure — no infinite retry, no sample fallback
  const step3 = machine.markFailedAndAdvance(142);
  assert.equal(step3.action, 'exhausted');
  assert.equal(step3.nextSource, null);
  assert.equal(step3.preservedPositionSec, 142);
});

test('Arabic Live TV detection and Arabic-first sorting lead every category section', () => {
  const sportsMixed = [
    { id: 'uk1', name: 'Sky Sports News', language: 'English', countryCode: 'UK', rawGroupTitle: 'Sports' },
    { id: 'ar1', name: 'SSC 1', language: 'Arabic', countryCode: 'SA', rawGroupTitle: 'Sports' },
    { id: 'us1', name: 'NBA TV', language: 'English', countryCode: 'US', rawGroupTitle: 'Sports' },
    { id: 'ar2', name: 'بي إن سبورتس الإخبارية', language: 'Arabic', countryCode: 'QA', rawGroupTitle: 'Sports' },
  ];

  const sortedSports = sortChannelsArabicFirst(sportsMixed);
  assert.equal(isArabicChannelPreview(sortedSports[0]), true);
  assert.equal(isArabicChannelPreview(sortedSports[1]), true);
  assert.equal(isArabicChannelPreview(sortedSports[2]), false);
  assert.equal(isArabicChannelPreview(sortedSports[3]), false);

  const kidsMixed = [
    { id: 'en_kid', name: 'Cartoon Network', language: 'English', countryCode: 'US', rawGroupTitle: 'Kids' },
    { id: 'ar_kid', name: 'Spacetoon', language: '', countryCode: '', rawGroupTitle: 'Kids' },
  ];
  const sortedKids = sortChannelsArabicFirst(kidsMixed);
  assert.equal(sortedKids[0].id, 'ar_kid');
});

test('Arabic Live TV excludes Romania/romance substring false positives and poisoned cached language tags', () => {
  const falsePositives = [
    { id: 'ro1', name: 'Minimax (Romania)', language: 'Romanian', country: 'RO', rawGroupTitle: 'Kids' },
    { id: 'ro2', name: 'Disney Channel (Romania)', language: 'Romanian', country: 'RO', rawGroupTitle: 'Kids' },
    { id: 'ro3', name: 'HBO (Romania)', language: 'Arabic', country: 'RO', rawGroupTitle: 'Movies' },
    { id: 'ro4', name: 'GREAT! romance', language: '', country: 'UK', rawGroupTitle: 'Movies' },
    { id: 'ro5', name: 'Euronews Romania', language: '', country: 'Global', rawGroupTitle: 'News' },
  ];
  for (const ch of falsePositives) {
    assert.equal(isArabicChannelPreview(ch), false, `Expected ${ch.name} NOT to match Arabic`);
  }

  // Genuine Oman / Arabic channels still match via word boundaries
  assert.equal(
    isArabicChannelPreview({ id: 'om1', name: 'Oman TV (1080p)', language: '', country: 'OM', rawGroupTitle: 'News' }),
    true
  );
  assert.equal(
    isArabicChannelPreview({ id: 'om2', name: 'Oman TV Sport', language: '', country: 'Global', rawGroupTitle: 'Sports' }),
    true
  );

  // Native Arabic channels outrank Al Jazeera English which outranks Sky Sports News
  const sorted = sortChannelsArabicFirst([
    { id: 'uk', name: 'Sky Sports News', language: 'English', country: 'UK', rawGroupTitle: 'News' },
    { id: 'aj_en', name: 'Al Jazeera English', language: 'English', country: 'QA', rawGroupTitle: 'News' },
    { id: 'aj_ar', name: 'Al Jazeera (1080p)', language: 'Arabic', country: 'QA', rawGroupTitle: 'News' },
    { id: 'ar_script', name: 'الجزيرة مباشر', language: 'Arabic', country: 'QA', rawGroupTitle: 'News' },
  ]);
  assert.ok(sorted[0].id === 'aj_ar' || sorted[0].id === 'ar_script');
  assert.equal(sorted[2].id, 'aj_en');
  assert.equal(sorted[3].id, 'uk');
});

test('rankStreamSources prioritizes browser-compatible adaptive HLS/MP4 streams over 10-bit HEVC MKV files when HEVC is unsupported', () => {
  const ranked = rankStreamSources(
    [
      {
        providerId: 'hdhub',
        providerName: 'HdHub',
        providerKind: 'stremio',
        url: 'https://cdn.example.com/Inception.2010.1080p.HEVC.x265.mkv',
        title: '1080p HEVC MKV',
      },
      {
        providerId: 'openstream_phoenix',
        providerName: 'Phoenix · VidRock',
        providerKind: 'stremio',
        url: 'https://cdn.example.com/inception/master.m3u8',
        title: 'Phoenix · VidRock — بث مباشر (1080p HLS)',
        isAdaptive: true,
        subtitles: [{ url: 'https://sub.example.com/ar.vtt', label: 'Arabic', languageCode: 'ar' }],
      },
    ],
    {
      supportsHevc: false,
      preferBrowserCompatible: true,
    }
  );

  assert.equal(ranked.length, 2);
  assert.equal(ranked[0].providerId, 'openstream_phoenix');
  assert.equal(ranked[0].subtitles.length, 1);
  assert.equal(ranked[1].providerId, 'hdhub');
});
