import React, { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import {
  ArrowLeft,
  AtSign,
  Check,
  ChevronDown,
  ChevronRight,
  ChevronUp,
  Download,
  Loader2,
  MoreHorizontal,
  Music,
  Paintbrush,
  Pause,
  Play,
  Search,
  SmilePlus,
  Sparkles,
  Star,
  Trash2,
  Undo2,
  UserCheck,
  Volume2,
  VolumeX,
  X,
} from 'lucide-react';
import { Image, Modal, Platform, ScrollView, Text, TextInput, TouchableOpacity, View } from 'react-native';
import { Video } from './ExpoMediaCompat';

export type StoryOverlayItem = {
  id: string;
  type: 'text' | 'sticker' | 'mention';
  content: string;
  color: string;
  bg?: string;
  x: number; // 0..1 normalized
  y: number; // 0..1 normalized
  scale: number;
};

export type StoryDrawPath = {
  id: string;
  color: string;
  width: number;
  d: string;
};

export type StoryFilterId =
  | 'normal'
  | 'warm'
  | 'cool'
  | 'vintage'
  | 'bw'
  | 'vibrant'
  | 'drama'
  | 'fade';

export type StoryEffectId =
  | 'none'
  | 'glow'
  | 'vignette'
  | 'warm_light'
  | 'neon'
  | 'dreamy';

export type StoryAudience = 'everyone' | 'close_friends';

export type StoryPublishPayload = {
  uri: string;
  mediaType: 'image' | 'video';
  caption: string;
  audience: StoryAudience;
  filter: StoryFilterId;
  effect: StoryEffectId;
  labelAi: boolean;
  paidPartnership: boolean;
  musicTitle?: string;
  musicArtist?: string;
  musicAudioUrl?: string;
  overlays: StoryOverlayItem[];
  drawingPaths: StoryDrawPath[];
  muted?: boolean;
};

export const STORY_FILTERS: Array<{ id: StoryFilterId; label: string; css: string; swatch: string }> = [
  { id: 'normal', label: 'Normal', css: 'none', swatch: '#3A3A3C' },
  { id: 'warm', label: 'Warm', css: 'contrast(1.04) saturate(1.22) sepia(0.18)', swatch: '#D97706' },
  { id: 'cool', label: 'Cool', css: 'contrast(1.06) saturate(1.08) hue-rotate(-14deg)', swatch: '#2563EB' },
  { id: 'vintage', label: 'Vintage', css: 'sepia(0.38) contrast(0.95) brightness(0.97)', swatch: '#92400E' },
  { id: 'bw', label: 'B&W', css: 'grayscale(1) contrast(1.14)', swatch: '#6B7280' },
  { id: 'vibrant', label: 'Vibrant', css: 'saturate(1.48) contrast(1.08)', swatch: '#E11D48' },
  { id: 'drama', label: 'Drama', css: 'contrast(1.28) brightness(0.9) saturate(1.1)', swatch: '#1F2937' },
  { id: 'fade', label: 'Fade', css: 'contrast(0.86) brightness(1.08) saturate(0.88)', swatch: '#9CA3AF' },
];

export const STORY_EFFECTS: Array<{ id: StoryEffectId; label: string; css: string }> = [
  { id: 'none', label: 'None', css: 'transparent' },
  { id: 'glow', label: 'Soft Glow', css: 'radial-gradient(circle at 50% 40%, rgba(255,255,255,0.22), transparent 65%)' },
  { id: 'vignette', label: 'Vignette', css: 'radial-gradient(circle at 50% 50%, transparent 48%, rgba(0,0,0,0.68) 100%)' },
  { id: 'warm_light', label: 'Sunset', css: 'linear-gradient(155deg, rgba(255,138,0,0.34) 0%, rgba(255,0,102,0.18) 55%, rgba(0,0,0,0.15) 100%)' },
  { id: 'neon', label: 'Neon', css: 'linear-gradient(135deg, rgba(0,229,255,0.22) 0%, rgba(168,85,247,0.22) 55%, rgba(255,0,128,0.22) 100%)' },
  { id: 'dreamy', label: 'Dreamy', css: 'linear-gradient(180deg, rgba(253,186,116,0.22) 0%, rgba(196,181,253,0.16) 50%, rgba(244,114,182,0.22) 100%)' },
];

export const getStoryFilterCss = (filter?: string): string => {
  const found = STORY_FILTERS.find((f) => f.id === filter);
  return found ? found.css : 'none';
};

export const getStoryEffectCss = (effect?: string): string => {
  const found = STORY_EFFECTS.find((e) => e.id === effect);
  return found ? found.css : 'transparent';
};

const QUICK_STICKERS = [
  '🔥', '❤️', '😂', '😍', '✨', '🎉', '👏', '🇮🇳',
  '💯', '🎵', '😎', '🙌', '💫', '🤩', '🥳', '💖',
  '⚡', '🌟', '👑', '🥹', '🤝', '🫶', '💥', '🎬',
];

const TEXT_COLORS = [
  '#FFFFFF', '#000000', '#FACC15', '#EF4444', '#EC4899', '#3B82F6', '#22C55E', '#A855F7',
];

const DRAW_COLORS = [
  '#FFFFFF', '#FACC15', '#EF4444', '#EC4899', '#38BDF8', '#22C55E', '#A855F7', '#000000',
];

type SongOption = {
  id?: string;
  title?: string;
  artist?: string;
  audioUrl?: string;
  coverUrl?: string;
  cover?: string;
  duration?: string;
};

type StoryEditorModalProps = {
  visible: boolean;
  media: { uri: string; mediaType: 'image' | 'video' } | null;
  userAvatar?: string;
  userName?: string;
  userHandle?: string;
  initialCaption?: string;
  selectedSong?: SongOption | null;
  availableSongs?: SongOption[];
  insetsTop?: number;
  insetsBottom?: number;
  onClose: () => void;
  onPublish: (payload: StoryPublishPayload) => void;
  onPickFromGallery?: () => void;
  onSelectSong?: (song: SongOption | null) => void;
};

type ActivePanel =
  | null
  | 'text'
  | 'stickers'
  | 'music'
  | 'restyle'
  | 'effects'
  | 'mention'
  | 'draw'
  | 'more';

const LabelAiIcon = ({ size = 21, color = '#fff' }: { size?: number; color?: string }) => (
  <svg width={size} height={size} viewBox="0 0 24 24" fill="none" stroke={color} strokeWidth={2} strokeLinecap="round" strokeLinejoin="round">
    <rect x="4" y="4" width="16" height="16" rx="4" />
    <path d="M12 8.2L13.1 11L15.9 12.1L13.1 13.2L12 16L10.9 13.2L8.1 12.1L10.9 11L12 8.2Z" fill={color} stroke="none" />
  </svg>
);

const DrawSquiggleIcon = ({ size = 20, color = '#fff' }: { size?: number; color?: string }) => (
  <svg width={size} height={size} viewBox="0 0 24 24" fill="none" stroke={color} strokeWidth={2.2} strokeLinecap="round" strokeLinejoin="round">
    <path d="M4 18C6 11 10 9 11 12C12 15 15 16 17 11C18.2 8 19.5 6.5 20.5 6" />
  </svg>
);

export default function StoryEditorModal({
  visible,
  media,
  userAvatar = '',
  userName = 'You',
  userHandle = '',
  initialCaption = '',
  selectedSong = null,
  availableSongs = [],
  insetsTop = 0,
  insetsBottom = 0,
  onClose,
  onPublish,
  onPickFromGallery,
  onSelectSong,
}: StoryEditorModalProps) {
  const [caption, setCaption] = useState(initialCaption);
  const [toolsExpanded, setToolsExpanded] = useState(false);
  const [activePanel, setActivePanel] = useState<ActivePanel>(null);
  const [filter, setFilter] = useState<StoryFilterId>('normal');
  const [effect, setEffect] = useState<StoryEffectId>('none');
  const [labelAi, setLabelAi] = useState(false);
  const [paidPartnership, setPaidPartnership] = useState(false);
  const [muted, setMuted] = useState(false);
  const [audience, setAudience] = useState<StoryAudience>('everyone');
  const [overlays, setOverlays] = useState<StoryOverlayItem[]>([]);
  const [drawingPaths, setDrawingPaths] = useState<StoryDrawPath[]>([]);
  const [drawColor, setDrawColor] = useState('#FFFFFF');
  const [draftText, setDraftText] = useState('');
  const [draftTextColor, setDraftTextColor] = useState('#FFFFFF');
  const [draftTextBg, setDraftTextBg] = useState(true);
  const [draftMention, setDraftMention] = useState('');
  const [localSong, setLocalSong] = useState<SongOption | null>(selectedSong || null);
  const [selectedOverlayId, setSelectedOverlayId] = useState<string | null>(null);
  const [isDraggingOverlay, setIsDraggingOverlay] = useState(false);
  const [isOverTrash, setIsOverTrash] = useState(false);
  const [musicSearchQuery, setMusicSearchQuery] = useState('');
  const [fetchedSongs, setFetchedSongs] = useState<SongOption[]>([]);
  const [musicSearchResults, setMusicSearchResults] = useState<SongOption[]>([]);
  const [musicLoading, setMusicLoading] = useState(false);
  const [previewPlayingUrl, setPreviewPlayingUrl] = useState<string | null>(null);
  const [toastMsg, setToastMsg] = useState('');

  const previewContainerRef = useRef<HTMLDivElement | null>(null);
  const activeStrokeRef = useRef<{ id: string; points: Array<{ x: number; y: number }>; color: string } | null>(null);
  const draggingOverlayRef = useRef<{ id: string; startX: number; startY: number; origX: number; origY: number; moved: boolean } | null>(null);
  const isOverTrashRef = useRef(false);
  const audioRef = useRef<HTMLAudioElement | null>(null);
  const toastTimerRef = useRef<any>(null);

  const showToast = useCallback((msg: string) => {
    setToastMsg(msg);
    if (toastTimerRef.current) clearTimeout(toastTimerRef.current);
    toastTimerRef.current = setTimeout(() => setToastMsg(''), 1800);
  }, []);

  const stopStoryAudio = useCallback(() => {
    try {
      if (audioRef.current) {
        audioRef.current.pause();
        audioRef.current.currentTime = 0;
      }
    } catch {}
    setPreviewPlayingUrl(null);
  }, []);

  const toggleAudioPreview = useCallback(
    (url?: string) => {
      const cleanUrl = String(url || '').trim();
      if (!cleanUrl || typeof Audio === 'undefined') {
        showToast('Preview unavailable');
        return;
      }
      if (previewPlayingUrl === cleanUrl) {
        stopStoryAudio();
        return;
      }
      try {
        if (!audioRef.current) {
          audioRef.current = new window.Audio();
          audioRef.current.loop = true;
          audioRef.current.volume = 0.85;
        }
        audioRef.current.src = cleanUrl;
        audioRef.current.play().then(() => {
          setPreviewPlayingUrl(cleanUrl);
        }).catch(() => {
          showToast('Tap again to play audio');
        });
      } catch {
        showToast('Could not play audio');
      }
    },
    [previewPlayingUrl, stopStoryAudio, showToast],
  );

  useEffect(() => {
    if (visible && media?.uri) {
      setCaption(initialCaption || '');
      setToolsExpanded(false);
      setActivePanel(null);
      setFilter('normal');
      setEffect('none');
      setLabelAi(false);
      setPaidPartnership(false);
      setMuted(false);
      setAudience('everyone');
      setOverlays([]);
      setDrawingPaths([]);
      setDraftText('');
      setDraftMention('');
      setSelectedOverlayId(null);
      setIsDraggingOverlay(false);
      setIsOverTrash(false);
      setMusicSearchQuery('');
      setMusicSearchResults([]);
      setLocalSong(selectedSong || null);
    } else if (!visible) {
      stopStoryAudio();
    }
  }, [visible, media?.uri, initialCaption, selectedSong, stopStoryAudio]);

  // Helper to fetch songs via local backend proxy with iTunes fallback
  const querySongs = useCallback(async (q: string): Promise<SongOption[]> => {
    const query = q.trim() || 'hindi bollywood hits';
    try {
      const res = await fetch(`/api/music/search?q=${encodeURIComponent(query)}`);
      const json = await res.json();
      if (json?.success && Array.isArray(json.results) && json.results.length > 0) {
        return json.results.map((r: any) => ({
          id: String(r.id || r.trackId || Math.random()),
          title: r.title || r.trackName || 'Untitled',
          artist: r.artist || r.artistName || '',
          audioUrl: r.audioUrl || r.previewUrl || '',
          cover: r.cover || r.coverUrl || r.artworkUrl100 || '',
          coverUrl: r.coverUrl || r.cover || r.artworkUrl100 || '',
          duration: r.duration || '0:30',
        }));
      }
    } catch {}
    try {
      const res = await fetch(
        `https://itunes.apple.com/search?term=${encodeURIComponent(query)}&media=music&entity=song&limit=25&country=in`,
      );
      const data = await res.json();
      if (Array.isArray(data?.results)) {
        return data.results
          .filter((r: any) => r.previewUrl)
          .map((r: any) => ({
            id: `itunes_${r.trackId}`,
            title: r.trackName,
            artist: r.artistName,
            audioUrl: r.previewUrl,
            cover: String(r.artworkUrl100 || r.artworkUrl60 || '').replace('100x100', '200x200'),
            coverUrl: String(r.artworkUrl100 || r.artworkUrl60 || '').replace('100x100', '200x200'),
            duration: r.trackTimeMillis
              ? `${Math.floor(r.trackTimeMillis / 60000)}:${String(Math.floor((r.trackTimeMillis % 60000) / 1000)).padStart(2, '0')}`
              : '0:30',
          }));
      }
    } catch {}
    return [];
  }, []);

  // Auto-load trending songs whenever Story Editor Music panel opens
  useEffect(() => {
    if (!visible || activePanel !== 'music') return;
    if (fetchedSongs.length > 0) return;
    let cancelled = false;
    setMusicLoading(true);
    void querySongs('hindi bollywood hits').then((list) => {
      if (!cancelled) {
        setFetchedSongs(list);
        setMusicLoading(false);
      }
    });
    return () => {
      cancelled = true;
    };
  }, [visible, activePanel, fetchedSongs.length, querySongs]);

  // Debounced live song search inside Story Editor
  useEffect(() => {
    if (!visible || activePanel !== 'music') return;
    const q = musicSearchQuery.trim();
    if (!q) {
      setMusicSearchResults([]);
      return;
    }
    let cancelled = false;
    setMusicLoading(true);
    const timer = setTimeout(() => {
      void querySongs(q).then((list) => {
        if (!cancelled) {
          setMusicSearchResults(list);
          setMusicLoading(false);
        }
      });
    }, 350);
    return () => {
      cancelled = true;
      clearTimeout(timer);
    };
  }, [visible, activePanel, musicSearchQuery, querySongs]);

  useEffect(() => {
    return () => {
      if (toastTimerRef.current) clearTimeout(toastTimerRef.current);
      try {
        if (audioRef.current) {
          audioRef.current.pause();
          audioRef.current = null;
        }
      } catch {}
    };
  }, []);


  const handleSaveMedia = useCallback(() => {
    if (!media?.uri || typeof document === 'undefined') return;
    try {
      const a = document.createElement('a');
      a.href = media.uri;
      a.download = `masti-story-${Date.now()}.${media.mediaType === 'video' ? 'mp4' : 'jpg'}`;
      document.body.appendChild(a);
      a.click();
      document.body.removeChild(a);
      showToast('Saved to device');
    } catch {
      showToast('Unable to save');
    }
  }, [media, showToast]);

  const handlePublish = useCallback(
    (overrideAudience?: StoryAudience) => {
      if (!media) return;
      onPublish({
        uri: media.uri,
        mediaType: media.mediaType,
        caption: caption.trim(),
        audience: overrideAudience || audience,
        filter,
        effect,
        labelAi,
        paidPartnership,
        musicTitle: localSong?.title || undefined,
        musicArtist: localSong?.artist || undefined,
        musicAudioUrl: localSong?.audioUrl || undefined,
        overlays,
        drawingPaths,
        muted,
      });
    },
    [media, caption, audience, filter, effect, labelAi, paidPartnership, localSong, overlays, drawingPaths, muted, onPublish],
  );

  const addTextOverlay = useCallback(() => {
    const trimmed = draftText.trim();
    if (!trimmed) {
      setActivePanel(null);
      return;
    }
    setOverlays((prev) => [
      ...prev,
      {
        id: `txt_${Date.now()}_${Math.random().toString(36).slice(2, 6)}`,
        type: 'text',
        content: trimmed,
        color: draftTextColor,
        bg: draftTextBg
          ? draftTextColor.toUpperCase() === '#FFFFFF'
            ? 'rgba(0,0,0,0.62)'
            : 'rgba(255,255,255,0.9)'
          : 'transparent',
        x: 0.5,
        y: 0.44,
        scale: 1,
      },
    ]);
    setDraftText('');
    setActivePanel(null);
  }, [draftText, draftTextColor, draftTextBg]);

  const addStickerOverlay = useCallback((emoji: string) => {
    setOverlays((prev) => [
      ...prev,
      {
        id: `stk_${Date.now()}_${Math.random().toString(36).slice(2, 6)}`,
        type: 'sticker',
        content: emoji,
        color: '#FFFFFF',
        x: 0.5,
        y: 0.38 + (prev.length % 3) * 0.06,
        scale: 1,
      },
    ]);
    setActivePanel(null);
  }, []);

  const addMentionOverlay = useCallback(() => {
    const cleaned = draftMention.trim().replace(/^@+/, '');
    if (!cleaned) {
      setActivePanel(null);
      return;
    }
    setOverlays((prev) => [
      ...prev,
      {
        id: `mnt_${Date.now()}_${Math.random().toString(36).slice(2, 6)}`,
        type: 'mention',
        content: `@${cleaned}`,
        color: '#FFFFFF',
        bg: 'linear-gradient(90deg, #F97316, #EC4899)',
        x: 0.5,
        y: 0.52,
        scale: 1,
      },
    ]);
    setDraftMention('');
    setActivePanel(null);
  }, [draftMention]);

  const removeOverlay = useCallback((id: string) => {
    setOverlays((prev) => prev.filter((item) => item.id !== id));
  }, []);

  const handleClearEdits = useCallback(() => {
    setFilter('normal');
    setEffect('none');
    setLabelAi(false);
    setPaidPartnership(false);
    setOverlays([]);
    setDrawingPaths([]);
    setLocalSong(null);
    onSelectSong?.(null);
    setCaption('');
    setActivePanel(null);
    showToast('Edits cleared');
  }, [onSelectSong, showToast]);

  const buildSvgPath = (pts: Array<{ x: number; y: number }>) => {
    if (pts.length === 0) return '';
    if (pts.length === 1) return `M ${pts[0].x.toFixed(1)} ${pts[0].y.toFixed(1)} L ${(pts[0].x + 0.5).toFixed(1)} ${pts[0].y.toFixed(1)}`;
    return pts.map((p, idx) => `${idx === 0 ? 'M' : 'L'} ${p.x.toFixed(1)} ${p.y.toFixed(1)}`).join(' ');
  };

  const handleDrawPointerDown = (e: any) => {
    if (activePanel !== 'draw' || !previewContainerRef.current) return;
    const rect = previewContainerRef.current.getBoundingClientRect();
    const x = ((e.clientX - rect.left) / rect.width) * 100;
    const y = ((e.clientY - rect.top) / rect.height) * 100;
    const id = `drw_${Date.now()}_${Math.random().toString(36).slice(2, 6)}`;
    activeStrokeRef.current = { id, points: [{ x, y }], color: drawColor };
    setDrawingPaths((prev) => [...prev, { id, color: drawColor, width: 1.1, d: buildSvgPath([{ x, y }]) }]);
    try { e.currentTarget.setPointerCapture?.(e.pointerId); } catch {}
  };

  const handleDrawPointerMove = (e: any) => {
    const stroke = activeStrokeRef.current;
    if (!stroke || activePanel !== 'draw' || !previewContainerRef.current) return;
    const rect = previewContainerRef.current.getBoundingClientRect();
    const x = Math.max(0, Math.min(100, ((e.clientX - rect.left) / rect.width) * 100));
    const y = Math.max(0, Math.min(100, ((e.clientY - rect.top) / rect.height) * 100));
    stroke.points.push({ x, y });
    const d = buildSvgPath(stroke.points);
    setDrawingPaths((prev) => prev.map((p) => (p.id === stroke.id ? { ...p, d } : p)));
  };

  const handleDrawPointerUp = () => {
    activeStrokeRef.current = null;
  };

  const handleOverlayPointerDown = (e: any, item: StoryOverlayItem) => {
    if (activePanel === 'draw') return;
    e.stopPropagation();
    setSelectedOverlayId(item.id);
    draggingOverlayRef.current = {
      id: item.id,
      startX: e.clientX,
      startY: e.clientY,
      origX: item.x,
      origY: item.y,
      moved: false,
    };
    isOverTrashRef.current = false;
    setIsOverTrash(false);
    try { e.currentTarget.setPointerCapture?.(e.pointerId); } catch {}
  };

  const handleOverlayPointerMove = (e: any) => {
    const drag = draggingOverlayRef.current;
    if (!drag || !previewContainerRef.current) return;
    const rect = previewContainerRef.current.getBoundingClientRect();
    const dxPx = e.clientX - drag.startX;
    const dyPx = e.clientY - drag.startY;
    if (!drag.moved && (Math.abs(dxPx) > 6 || Math.abs(dyPx) > 6)) {
      drag.moved = true;
      setIsDraggingOverlay(true);
    }
    const dx = dxPx / Math.max(1, rect.width);
    const dy = dyPx / Math.max(1, rect.height);
    const nx = Math.max(0.08, Math.min(0.92, drag.origX + dx));
    const ny = Math.max(0.08, Math.min(0.92, drag.origY + dy));
    const overTrash = drag.moved && ny > 0.78 && nx > 0.3 && nx < 0.7;
    if (overTrash !== isOverTrashRef.current) {
      isOverTrashRef.current = overTrash;
      setIsOverTrash(overTrash);
    }
    setOverlays((prev) => prev.map((it) => (it.id === drag.id ? { ...it, x: nx, y: ny } : it)));
  };

  const handleOverlayPointerUp = () => {
    const drag = draggingOverlayRef.current;
    if (drag && isOverTrashRef.current) {
      const removeId = drag.id;
      setOverlays((prev) => prev.filter((item) => item.id !== removeId));
      setSelectedOverlayId((cur) => (cur === removeId ? null : cur));
      showToast('Removed');
    }
    draggingOverlayRef.current = null;
    isOverTrashRef.current = false;
    setIsDraggingOverlay(false);
    setIsOverTrash(false);
  };

  const avatarInitial = useMemo(() => {
    const src = String(userName || userHandle || 'Y').trim().replace(/^@+/, '');
    return (src[0] || 'Y').toUpperCase();
  }, [userName, userHandle]);

  const filterCss = useMemo(() => getStoryFilterCss(filter), [filter]);
  const effectCss = useMemo(() => getStoryEffectCss(effect), [effect]);

  const primaryTools = [
    {
      id: 'text',
      label: 'Text',
      active: activePanel === 'text',
      icon: <Text style={{ color: '#fff', fontSize: 18, fontWeight: '800', letterSpacing: -0.5 }}>Aa</Text>,
      onPress: () => setActivePanel((p) => (p === 'text' ? null : 'text')),
    },
    {
      id: 'stickers',
      label: 'Stickers',
      active: activePanel === 'stickers',
      icon: <SmilePlus size={20} color="#fff" strokeWidth={2.1} />,
      onPress: () => setActivePanel((p) => (p === 'stickers' ? null : 'stickers')),
    },
    {
      id: 'music',
      label: 'Music',
      active: activePanel === 'music' || Boolean(localSong?.title),
      icon: <Music size={19} color={localSong?.title ? '#60A5FA' : '#fff'} strokeWidth={2.1} />,
      onPress: () => setActivePanel((p) => (p === 'music' ? null : 'music')),
    },
    {
      id: 'restyle',
      label: 'Restyle',
      active: activePanel === 'restyle' || filter !== 'normal',
      icon: <Paintbrush size={19} color={filter !== 'normal' ? '#FBBF24' : '#fff'} strokeWidth={2.1} />,
      onPress: () => setActivePanel((p) => (p === 'restyle' ? null : 'restyle')),
    },
    {
      id: 'label_ai',
      label: 'Label AI',
      active: labelAi,
      icon: <LabelAiIcon size={20} color={labelAi ? '#A78BFA' : '#fff'} />,
      onPress: () => {
        setLabelAi((v) => {
          const next = !v;
          showToast(next ? 'AI label added' : 'AI label removed');
          return next;
        });
      },
    },
  ];

  const extraTools = [
    {
      id: 'effects',
      label: 'Effects',
      active: activePanel === 'effects' || effect !== 'none',
      icon: <Sparkles size={19} color={effect !== 'none' ? '#F472B6' : '#fff'} strokeWidth={2.1} />,
      onPress: () => setActivePanel((p) => (p === 'effects' ? null : 'effects')),
    },
    {
      id: 'mention',
      label: 'Mention',
      active: activePanel === 'mention',
      icon: <AtSign size={19} color="#fff" strokeWidth={2.2} />,
      onPress: () => setActivePanel((p) => (p === 'mention' ? null : 'mention')),
    },
    {
      id: 'draw',
      label: 'Draw',
      active: activePanel === 'draw',
      icon: <DrawSquiggleIcon size={20} color={activePanel === 'draw' ? '#FACC15' : '#fff'} />,
      onPress: () => setActivePanel((p) => (p === 'draw' ? null : 'draw')),
    },
    {
      id: 'save',
      label: 'Save',
      active: false,
      icon: <Download size={19} color="#fff" strokeWidth={2.1} />,
      onPress: handleSaveMedia,
    },
    {
      id: 'partnership',
      label: 'Partnership',
      active: paidPartnership,
      icon: <UserCheck size={19} color={paidPartnership ? '#34D399' : '#fff'} strokeWidth={2.1} />,
      onPress: () => {
        setPaidPartnership((v) => {
          const next = !v;
          showToast(next ? 'Paid partnership label on' : 'Paid partnership label off');
          return next;
        });
      },
    },
    {
      id: 'more',
      label: 'More',
      active: activePanel === 'more',
      icon: <MoreHorizontal size={20} color="#fff" strokeWidth={2.2} />,
      onPress: () => setActivePanel((p) => (p === 'more' ? null : 'more')),
    },
  ];

  const visibleTools = toolsExpanded ? [...primaryTools, ...extraTools] : primaryTools;

  if (!visible || !media) return null;

  return (
    <Modal visible={visible} animationType="slide" transparent={false} onRequestClose={onClose}>
      <View
        style={{
          flex: 1,
          backgroundColor: '#000',
          paddingTop: Math.max(insetsTop, 8),
          paddingBottom: Math.max(insetsBottom, 10),
        }}
      >
        {/* Main rounded vertical Story canvas */}
        <View
          ref={previewContainerRef as any}
          style={{
            flex: 1,
            position: 'relative',
            overflow: 'hidden',
            borderRadius: 22,
            marginHorizontal: 2,
            backgroundColor: '#111',
          }}
        >
          {/* Media preview */}
          <View
            style={{
              position: 'absolute',
              top: 0,
              left: 0,
              right: 0,
              bottom: 0,
              ...(Platform.OS === 'web' ? ({ filter: filterCss } as any) : null),
            }}
          >
            {media.mediaType === 'video' ? (
              <Video
                source={{ uri: media.uri }}
                style={{ width: '100%', height: '100%' }}
                resizeMode="cover"
                shouldPlay
                isLooping
                isMuted={muted}
                useNativeControls={false}
              />
            ) : (
              <Image
                source={{ uri: media.uri }}
                style={{ width: '100%', height: '100%' }}
                resizeMode="cover"
              />
            )}
          </View>

          {/* Effect gradient layer */}
          {effect !== 'none' && Platform.OS === 'web' ? (
            <div
              style={{
                position: 'absolute',
                inset: 0,
                pointerEvents: 'none',
                background: effectCss,
              }}
            />
          ) : null}

          {/* Subtle top/bottom vignette for control legibility */}
          {Platform.OS === 'web' ? (
            <div
              style={{
                position: 'absolute',
                inset: 0,
                pointerEvents: 'none',
                background:
                  'linear-gradient(180deg, rgba(0,0,0,0.28) 0%, rgba(0,0,0,0) 18%, rgba(0,0,0,0) 76%, rgba(0,0,0,0.42) 100%)',
              }}
            />
          ) : null}

          {/* Freehand Drawing SVG layer */}
          {Platform.OS === 'web' ? (
            <div
              onPointerDown={handleDrawPointerDown}
              onPointerMove={handleDrawPointerMove}
              onPointerUp={handleDrawPointerUp}
              onPointerCancel={handleDrawPointerUp}
              style={{
                position: 'absolute',
                inset: 0,
                touchAction: activePanel === 'draw' ? 'none' : 'auto',
                pointerEvents: activePanel === 'draw' ? 'auto' : 'none',
                cursor: activePanel === 'draw' ? 'crosshair' : 'default',
                zIndex: 4,
              }}
            >
              <svg
                viewBox="0 0 100 100"
                preserveAspectRatio="none"
                style={{ width: '100%', height: '100%', display: 'block' }}
              >
                {drawingPaths.map((p) => (
                  <path
                    key={p.id}
                    d={p.d}
                    stroke={p.color}
                    strokeWidth={p.width}
                    fill="none"
                    strokeLinecap="round"
                    strokeLinejoin="round"
                  />
                ))}
              </svg>
            </div>
          ) : null}

          {/* Transparent tap layer to deselect active text/sticker */}
          {Platform.OS === 'web' && selectedOverlayId && activePanel !== 'draw' ? (
            <div
              onClick={() => setSelectedOverlayId(null)}
              style={{
                position: 'absolute',
                inset: 0,
                zIndex: 5,
              }}
            />
          ) : null}

          {/* Draggable Overlays (Text / Stickers / Mentions) */}
          {Platform.OS === 'web'
            ? overlays.map((item) => {
                const isSelected = selectedOverlayId === item.id;
                return (
                  <div
                    key={item.id}
                    onPointerDown={(e) => handleOverlayPointerDown(e, item)}
                    onPointerMove={handleOverlayPointerMove}
                    onPointerUp={handleOverlayPointerUp}
                    onPointerCancel={handleOverlayPointerUp}
                    onDoubleClick={() => {
                      removeOverlay(item.id);
                      setSelectedOverlayId((cur) => (cur === item.id ? null : cur));
                      showToast('Removed');
                    }}
                    title="Drag to move · Tap X or drag to bin to delete"
                    style={{
                      position: 'absolute',
                      left: `${item.x * 100}%`,
                      top: `${item.y * 100}%`,
                      transform: `translate(-50%, -50%) scale(${item.scale * (isDraggingOverlay && isSelected && isOverTrash ? 0.65 : 1)})`,
                      cursor: isDraggingOverlay && isSelected ? 'grabbing' : 'grab',
                      userSelect: 'none',
                      touchAction: 'none',
                      zIndex: isSelected ? 9 : 6,
                      maxWidth: '82%',
                      textAlign: 'center',
                      padding: isSelected ? 6 : 0,
                      borderRadius: 12,
                      border: isSelected ? '1.5px dashed rgba(255,255,255,0.85)' : '1.5px solid transparent',
                      transition: isDraggingOverlay && isSelected ? 'none' : 'transform 120ms ease',
                      opacity: isDraggingOverlay && isSelected && isOverTrash ? 0.72 : 1,
                    }}
                  >
                    {isSelected && !isDraggingOverlay ? (
                      <button
                        type="button"
                        aria-label="Delete item"
                        onPointerDown={(e) => e.stopPropagation()}
                        onClick={(e) => {
                          e.stopPropagation();
                          removeOverlay(item.id);
                          setSelectedOverlayId(null);
                          showToast('Removed');
                        }}
                        style={{
                          position: 'absolute',
                          top: -12,
                          right: -12,
                          width: 26,
                          height: 26,
                          borderRadius: 13,
                          border: '2px solid #fff',
                          background: '#EF4444',
                          color: '#fff',
                          display: 'flex',
                          alignItems: 'center',
                          justifyContent: 'center',
                          cursor: 'pointer',
                          padding: 0,
                          boxShadow: '0 2px 8px rgba(0,0,0,0.45)',
                        }}
                      >
                        <X size={14} strokeWidth={3} />
                      </button>
                    ) : null}
                    {item.type === 'sticker' ? (
                      <span style={{ fontSize: 52, lineHeight: 1, filter: 'drop-shadow(0 3px 8px rgba(0,0,0,0.4))' }}>
                        {item.content}
                      </span>
                    ) : item.type === 'mention' ? (
                      <span
                        style={{
                          display: 'inline-block',
                          padding: '6px 14px',
                          borderRadius: 10,
                          background: item.bg || 'linear-gradient(90deg, #F97316, #EC4899)',
                          color: '#fff',
                          fontWeight: 800,
                          fontSize: 17,
                          letterSpacing: 0.2,
                          boxShadow: '0 4px 12px rgba(0,0,0,0.32)',
                        }}
                      >
                        {item.content}
                      </span>
                    ) : (
                      <span
                        style={{
                          display: 'inline-block',
                          padding: item.bg && item.bg !== 'transparent' ? '6px 14px' : '2px 4px',
                          borderRadius: 10,
                          background: item.bg || 'transparent',
                          color: item.color,
                          fontWeight: 800,
                          fontSize: 22,
                          lineHeight: 1.25,
                          textShadow:
                            !item.bg || item.bg === 'transparent' ? '0 2px 8px rgba(0,0,0,0.72)' : 'none',
                        }}
                      >
                        {item.content}
                      </span>
                    )}
                  </div>
                );
              })
            : null}

          {/* Instagram-style Drag-to-Trash Drop Zone */}
          {isDraggingOverlay && (
            <View
              pointerEvents="none"
              style={{
                position: 'absolute',
                bottom: 24,
                alignSelf: 'center',
                alignItems: 'center',
                gap: 6,
                zIndex: 28,
              }}
            >
              <View
                style={{
                  width: isOverTrash ? 66 : 54,
                  height: isOverTrash ? 66 : 54,
                  borderRadius: 33,
                  backgroundColor: isOverTrash ? '#EF4444' : 'rgba(20,20,24,0.78)',
                  borderWidth: 2,
                  borderColor: isOverTrash ? '#fff' : 'rgba(255,255,255,0.65)',
                  alignItems: 'center',
                  justifyContent: 'center',
                }}
              >
                <Trash2 size={isOverTrash ? 28 : 23} color="#fff" strokeWidth={2.2} />
              </View>
              <Text
                style={{
                  color: '#fff',
                  fontSize: 12,
                  fontWeight: '700',
                  textShadowColor: 'rgba(0,0,0,0.8)',
                  textShadowOffset: { width: 0, height: 1 },
                  textShadowRadius: 4,
                }}
              >
                {isOverTrash ? 'Release to delete' : 'Drag here to delete'}
              </Text>
            </View>
          )}

          {/* Active Meta Chips (AI Label / Paid Partnership / Music) */}
          <View
            pointerEvents="box-none"
            style={{
              position: 'absolute',
              top: 66,
              left: 16,
              right: 76,
              flexDirection: 'row',
              flexWrap: 'wrap',
              gap: 6,
              zIndex: 7,
            }}
          >
            {labelAi && (
              <View
                style={{
                  flexDirection: 'row',
                  alignItems: 'center',
                  gap: 5,
                  paddingHorizontal: 10,
                  paddingVertical: 5,
                  borderRadius: 14,
                  backgroundColor: 'rgba(20,20,24,0.68)',
                }}
              >
                <LabelAiIcon size={13} color="#C4B5FD" />
                <Text style={{ color: '#fff', fontSize: 11.5, fontWeight: '700' }}>AI info</Text>
              </View>
            )}
            {paidPartnership && (
              <View
                style={{
                  flexDirection: 'row',
                  alignItems: 'center',
                  gap: 5,
                  paddingHorizontal: 10,
                  paddingVertical: 5,
                  borderRadius: 14,
                  backgroundColor: 'rgba(20,20,24,0.68)',
                }}
              >
                <UserCheck size={13} color="#34D399" />
                <Text style={{ color: '#fff', fontSize: 11.5, fontWeight: '700' }}>Paid partnership</Text>
              </View>
            )}
            {localSong?.title ? (
              <View
                style={{
                  flexDirection: 'row',
                  alignItems: 'center',
                  gap: 6,
                  paddingLeft: 10,
                  paddingRight: 6,
                  paddingVertical: 5,
                  borderRadius: 16,
                  backgroundColor: 'rgba(20,20,24,0.78)',
                  maxWidth: 230,
                  borderWidth: 1,
                  borderColor: 'rgba(255,255,255,0.16)',
                }}
              >
                <TouchableOpacity
                  onPress={() => toggleAudioPreview(localSong.audioUrl)}
                  style={{ flexDirection: 'row', alignItems: 'center', gap: 5, flexShrink: 1 }}
                >
                  {previewPlayingUrl === localSong.audioUrl && localSong.audioUrl ? (
                    <Pause size={13} color="#60A5FA" fill="#60A5FA" />
                  ) : (
                    <Music size={13} color="#60A5FA" />
                  )}
                  <Text style={{ color: '#fff', fontSize: 11.5, fontWeight: '700', flexShrink: 1 }} numberOfLines={1}>
                    {localSong.title}
                  </Text>
                </TouchableOpacity>
                <TouchableOpacity
                  onPress={() => {
                    stopStoryAudio();
                    setLocalSong(null);
                    onSelectSong?.(null);
                    showToast('Music removed');
                  }}
                  hitSlop={{ top: 6, bottom: 6, left: 6, right: 6 }}
                  style={{
                    width: 18,
                    height: 18,
                    borderRadius: 9,
                    backgroundColor: 'rgba(255,255,255,0.18)',
                    alignItems: 'center',
                    justifyContent: 'center',
                  }}
                >
                  <X size={11} color="#fff" strokeWidth={2.5} />
                </TouchableOpacity>
              </View>
            ) : null}
          </View>

          {/* Back Arrow Button (Top-left) — matches screenshot */}
          <TouchableOpacity
            activeOpacity={0.8}
            onPress={onClose}
            style={{
              position: 'absolute',
              top: 14,
              left: 12,
              width: 42,
              height: 42,
              borderRadius: 21,
              backgroundColor: 'rgba(38,38,40,0.68)',
              alignItems: 'center',
              justifyContent: 'center',
              zIndex: 12,
              ...(Platform.OS === 'web' ? ({ backdropFilter: 'blur(8px)' } as any) : null),
            }}
          >
            <ArrowLeft size={21} color="#fff" strokeWidth={2.3} />
          </TouchableOpacity>

          {/* Right Vertical Floating Toolbar (Collapsed / Expanded — exact match to screenshots) */}
          <View
            style={{
              position: 'absolute',
              top: 12,
              right: 10,
              alignItems: 'flex-end',
              gap: toolsExpanded ? 8 : 9,
              zIndex: 15,
            }}
          >
            {visibleTools.map((tool) => (
              <TouchableOpacity
                key={tool.id}
                activeOpacity={0.78}
                onPress={tool.onPress}
                style={{
                  flexDirection: 'row',
                  alignItems: 'center',
                  gap: 10,
                }}
              >
                {toolsExpanded ? (
                  <Text
                    style={{
                      color: '#fff',
                      fontSize: 14,
                      fontWeight: '700',
                      textShadowColor: 'rgba(0,0,0,0.65)',
                      textShadowOffset: { width: 0, height: 1 },
                      textShadowRadius: 5,
                    }}
                  >
                    {tool.label}
                  </Text>
                ) : null}
                <View
                  style={{
                    width: toolsExpanded ? 40 : 42,
                    height: toolsExpanded ? 40 : 42,
                    borderRadius: 21,
                    backgroundColor: tool.active
                      ? 'rgba(74,93,249,0.88)'
                      : 'rgba(54,54,58,0.72)',
                    alignItems: 'center',
                    justifyContent: 'center',
                    borderWidth: tool.active ? 1 : 0,
                    borderColor: 'rgba(255,255,255,0.45)',
                    ...(Platform.OS === 'web' ? ({ backdropFilter: 'blur(10px)' } as any) : null),
                  }}
                >
                  {tool.icon}
                </View>
              </TouchableOpacity>
            ))}

            {/* Expand / Collapse Chevron Pill */}
            <TouchableOpacity
              activeOpacity={0.78}
              onPress={() => setToolsExpanded((v) => !v)}
              style={{
                width: toolsExpanded ? 40 : 38,
                height: 28,
                borderRadius: 14,
                backgroundColor: 'rgba(54,54,58,0.76)',
                alignItems: 'center',
                justifyContent: 'center',
                marginTop: 1,
                alignSelf: 'flex-end',
                marginRight: toolsExpanded ? 0 : 2,
                ...(Platform.OS === 'web' ? ({ backdropFilter: 'blur(10px)' } as any) : null),
              }}
              accessibilityLabel={toolsExpanded ? 'Collapse tools' : 'Expand tools'}
            >
              {toolsExpanded ? (
                <ChevronUp size={18} color="#fff" strokeWidth={2.5} />
              ) : (
                <ChevronDown size={18} color="#fff" strokeWidth={2.5} />
              )}
            </TouchableOpacity>
          </View>

          {/* Subtle Toast inside preview */}
          {toastMsg ? (
            <View
              pointerEvents="none"
              style={{
                position: 'absolute',
                top: 20,
                alignSelf: 'center',
                backgroundColor: 'rgba(20,20,24,0.85)',
                paddingHorizontal: 14,
                paddingVertical: 7,
                borderRadius: 18,
                zIndex: 30,
              }}
            >
              <Text style={{ color: '#fff', fontSize: 12.5, fontWeight: '700' }}>{toastMsg}</Text>
            </View>
          ) : null}

          {/* Draw Mode Controls (top bar when drawing) */}
          {activePanel === 'draw' && (
            <View
              style={{
                position: 'absolute',
                top: 14,
                left: 62,
                right: 64,
                flexDirection: 'row',
                alignItems: 'center',
                justifyContent: 'space-between',
                backgroundColor: 'rgba(18,18,22,0.82)',
                borderRadius: 20,
                paddingHorizontal: 12,
                paddingVertical: 7,
                zIndex: 25,
              }}
            >
              <View style={{ flexDirection: 'row', alignItems: 'center', gap: 10 }}>
                <TouchableOpacity
                  onPress={() => setDrawingPaths((prev) => prev.slice(0, -1))}
                  disabled={drawingPaths.length === 0}
                  style={{ opacity: drawingPaths.length === 0 ? 0.35 : 1 }}
                >
                  <Undo2 size={18} color="#fff" />
                </TouchableOpacity>
                <TouchableOpacity
                  onPress={() => setDrawingPaths([])}
                  disabled={drawingPaths.length === 0}
                  style={{ opacity: drawingPaths.length === 0 ? 0.35 : 1 }}
                >
                  <Trash2 size={17} color="#F87171" />
                </TouchableOpacity>
              </View>
              <TouchableOpacity
                onPress={() => setActivePanel(null)}
                style={{
                  backgroundColor: '#4A5DF9',
                  paddingHorizontal: 12,
                  paddingVertical: 4,
                  borderRadius: 12,
                }}
              >
                <Text style={{ color: '#fff', fontSize: 12, fontWeight: '800' }}>Done</Text>
              </TouchableOpacity>
            </View>
          )}

          {/* Bottom-left "Add a caption..." input — matches screenshots */}
          {!activePanel && (
            <View
              style={{
                position: 'absolute',
                left: 14,
                right: 72,
                bottom: 14,
                zIndex: 10,
              }}
            >
              <TextInput
                value={caption}
                onChangeText={setCaption}
                placeholder="Add a caption..."
                placeholderTextColor="rgba(255,255,255,0.82)"
                maxLength={140}
                style={{
                  color: '#fff',
                  fontSize: 15,
                  fontWeight: '600',
                  paddingVertical: 6,
                  paddingHorizontal: 4,
                  backgroundColor: 'transparent',
                  textShadowColor: 'rgba(0,0,0,0.65)',
                  textShadowOffset: { width: 0, height: 1 },
                  textShadowRadius: 5,
                }}
              />
            </View>
          )}

          {/* Draw Color Swatches Tray */}
          {activePanel === 'draw' && (
            <View
              style={{
                position: 'absolute',
                left: 14,
                right: 14,
                bottom: 18,
                flexDirection: 'row',
                justifyContent: 'center',
                gap: 10,
                backgroundColor: 'rgba(18,18,22,0.78)',
                paddingVertical: 10,
                paddingHorizontal: 14,
                borderRadius: 24,
                zIndex: 25,
              }}
            >
              {DRAW_COLORS.map((c) => (
                <TouchableOpacity
                  key={c}
                  onPress={() => setDrawColor(c)}
                  style={{
                    width: 26,
                    height: 26,
                    borderRadius: 13,
                    backgroundColor: c,
                    borderWidth: drawColor === c ? 3 : 1.5,
                    borderColor: drawColor === c ? '#4A5DF9' : 'rgba(255,255,255,0.7)',
                  }}
                />
              ))}
            </View>
          )}

          {/* Text Composer Overlay */}
          {activePanel === 'text' && (
            <View
              style={{
                position: 'absolute',
                top: 0,
                left: 0,
                right: 0,
                bottom: 0,
                backgroundColor: 'rgba(0,0,0,0.52)',
                justifyContent: 'center',
                paddingHorizontal: 20,
                zIndex: 25,
              }}
            >
              <View style={{ position: 'absolute', top: 14, right: 14, flexDirection: 'row', gap: 10 }}>
                <TouchableOpacity
                  onPress={() => setDraftTextBg((v) => !v)}
                  style={{
                    paddingHorizontal: 12,
                    paddingVertical: 7,
                    borderRadius: 16,
                    backgroundColor: draftTextBg ? '#fff' : 'rgba(255,255,255,0.2)',
                  }}
                >
                  <Text style={{ color: draftTextBg ? '#000' : '#fff', fontWeight: '800', fontSize: 12 }}>
                    A Bg
                  </Text>
                </TouchableOpacity>
                <TouchableOpacity
                  onPress={addTextOverlay}
                  style={{
                    paddingHorizontal: 16,
                    paddingVertical: 7,
                    borderRadius: 16,
                    backgroundColor: '#4A5DF9',
                  }}
                >
                  <Text style={{ color: '#fff', fontWeight: '800', fontSize: 13 }}>Done</Text>
                </TouchableOpacity>
              </View>
              <TextInput
                value={draftText}
                onChangeText={setDraftText}
                placeholder="Type something..."
                placeholderTextColor="rgba(255,255,255,0.65)"
                autoFocus
                multiline
                maxLength={120}
                style={{
                  color: draftTextColor,
                  fontSize: 24,
                  fontWeight: '800',
                  textAlign: 'center',
                  paddingVertical: 10,
                  paddingHorizontal: 16,
                  borderRadius: 14,
                  backgroundColor: draftTextBg
                    ? draftTextColor.toUpperCase() === '#FFFFFF'
                      ? 'rgba(0,0,0,0.62)'
                      : 'rgba(255,255,255,0.9)'
                    : 'transparent',
                }}
              />
              <View style={{ flexDirection: 'row', justifyContent: 'center', gap: 10, marginTop: 18 }}>
                {TEXT_COLORS.map((c) => (
                  <TouchableOpacity
                    key={c}
                    onPress={() => setDraftTextColor(c)}
                    style={{
                      width: 28,
                      height: 28,
                      borderRadius: 14,
                      backgroundColor: c,
                      borderWidth: draftTextColor === c ? 3 : 1.5,
                      borderColor: draftTextColor === c ? '#4A5DF9' : '#fff',
                    }}
                  />
                ))}
              </View>
            </View>
          )}

          {/* Mention Composer Overlay */}
          {activePanel === 'mention' && (
            <View
              style={{
                position: 'absolute',
                top: 0,
                left: 0,
                right: 0,
                bottom: 0,
                backgroundColor: 'rgba(0,0,0,0.52)',
                justifyContent: 'center',
                paddingHorizontal: 24,
                zIndex: 25,
              }}
            >
              <View
                style={{
                  backgroundColor: '#1C1C1F',
                  borderRadius: 20,
                  padding: 16,
                  borderWidth: 1,
                  borderColor: 'rgba(255,255,255,0.12)',
                  gap: 12,
                }}
              >
                <View style={{ flexDirection: 'row', alignItems: 'center', justifyContent: 'space-between' }}>
                  <Text style={{ color: '#fff', fontSize: 15, fontWeight: '800' }}>Mention someone</Text>
                  <TouchableOpacity onPress={() => setActivePanel(null)}>
                    <X size={20} color="#fff" />
                  </TouchableOpacity>
                </View>
                <TextInput
                  value={draftMention}
                  onChangeText={setDraftMention}
                  placeholder="@username"
                  placeholderTextColor="rgba(255,255,255,0.5)"
                  autoFocus
                  maxLength={40}
                  style={{
                    color: '#fff',
                    fontSize: 16,
                    fontWeight: '700',
                    backgroundColor: '#2C2C30',
                    borderRadius: 12,
                    paddingHorizontal: 14,
                    paddingVertical: 11,
                  }}
                />
                <TouchableOpacity
                  onPress={addMentionOverlay}
                  style={{
                    backgroundColor: '#4A5DF9',
                    borderRadius: 14,
                    paddingVertical: 11,
                    alignItems: 'center',
                  }}
                >
                  <Text style={{ color: '#fff', fontSize: 14, fontWeight: '800' }}>Add Mention</Text>
                </TouchableOpacity>
              </View>
            </View>
          )}

          {/* Stickers Bottom Sheet */}
          {activePanel === 'stickers' && (
            <View
              style={{
                position: 'absolute',
                left: 10,
                right: 10,
                bottom: 10,
                backgroundColor: 'rgba(22,22,26,0.94)',
                borderRadius: 20,
                padding: 14,
                zIndex: 25,
                borderWidth: 1,
                borderColor: 'rgba(255,255,255,0.1)',
              }}
            >
              <View style={{ flexDirection: 'row', justifyContent: 'space-between', alignItems: 'center', marginBottom: 10 }}>
                <Text style={{ color: '#fff', fontSize: 14, fontWeight: '800' }}>Stickers</Text>
                <TouchableOpacity onPress={() => setActivePanel(null)}>
                  <X size={19} color="#fff" />
                </TouchableOpacity>
              </View>
              <View style={{ flexDirection: 'row', flexWrap: 'wrap', justifyContent: 'space-between', gap: 6 }}>
                {QUICK_STICKERS.map((emoji) => (
                  <TouchableOpacity
                    key={emoji}
                    onPress={() => addStickerOverlay(emoji)}
                    style={{
                      width: '12%',
                      minWidth: 38,
                      height: 40,
                      alignItems: 'center',
                      justifyContent: 'center',
                      borderRadius: 10,
                      backgroundColor: 'rgba(255,255,255,0.06)',
                    }}
                  >
                    <Text style={{ fontSize: 22 }}>{emoji}</Text>
                  </TouchableOpacity>
                ))}
              </View>
            </View>
          )}

          {/* Restyle / Filters Bottom Sheet */}
          {activePanel === 'restyle' && (
            <View
              style={{
                position: 'absolute',
                left: 10,
                right: 10,
                bottom: 10,
                backgroundColor: 'rgba(22,22,26,0.92)',
                borderRadius: 20,
                padding: 14,
                zIndex: 25,
                borderWidth: 1,
                borderColor: 'rgba(255,255,255,0.1)',
              }}
            >
              <View style={{ flexDirection: 'row', justifyContent: 'space-between', alignItems: 'center', marginBottom: 10 }}>
                <Text style={{ color: '#fff', fontSize: 14, fontWeight: '800' }}>Restyle / Filter</Text>
                <TouchableOpacity onPress={() => setActivePanel(null)}>
                  <Check size={19} color="#60A5FA" />
                </TouchableOpacity>
              </View>
              <View style={{ flexDirection: 'row', flexWrap: 'wrap', gap: 8 }}>
                {STORY_FILTERS.map((f) => {
                  const active = filter === f.id;
                  return (
                    <TouchableOpacity
                      key={f.id}
                      onPress={() => setFilter(f.id)}
                      style={{
                        flexDirection: 'row',
                        alignItems: 'center',
                        gap: 6,
                        paddingHorizontal: 11,
                        paddingVertical: 7,
                        borderRadius: 16,
                        backgroundColor: active ? '#4A5DF9' : 'rgba(255,255,255,0.1)',
                      }}
                    >
                      <View
                        style={{
                          width: 12,
                          height: 12,
                          borderRadius: 6,
                          backgroundColor: f.swatch,
                          borderWidth: 1,
                          borderColor: 'rgba(255,255,255,0.65)',
                        }}
                      />
                      <Text style={{ color: '#fff', fontSize: 12, fontWeight: '700' }}>{f.label}</Text>
                    </TouchableOpacity>
                  );
                })}
              </View>
            </View>
          )}

          {/* Effects Bottom Sheet */}
          {activePanel === 'effects' && (
            <View
              style={{
                position: 'absolute',
                left: 10,
                right: 10,
                bottom: 10,
                backgroundColor: 'rgba(22,22,26,0.92)',
                borderRadius: 20,
                padding: 14,
                zIndex: 25,
                borderWidth: 1,
                borderColor: 'rgba(255,255,255,0.1)',
              }}
            >
              <View style={{ flexDirection: 'row', justifyContent: 'space-between', alignItems: 'center', marginBottom: 10 }}>
                <Text style={{ color: '#fff', fontSize: 14, fontWeight: '800' }}>Effects</Text>
                <TouchableOpacity onPress={() => setActivePanel(null)}>
                  <Check size={19} color="#60A5FA" />
                </TouchableOpacity>
              </View>
              <View style={{ flexDirection: 'row', flexWrap: 'wrap', gap: 8 }}>
                {STORY_EFFECTS.map((ef) => {
                  const active = effect === ef.id;
                  return (
                    <TouchableOpacity
                      key={ef.id}
                      onPress={() => setEffect(ef.id)}
                      style={{
                        paddingHorizontal: 13,
                        paddingVertical: 8,
                        borderRadius: 16,
                        backgroundColor: active ? '#EC4899' : 'rgba(255,255,255,0.1)',
                      }}
                    >
                      <Text style={{ color: '#fff', fontSize: 12.5, fontWeight: '700' }}>{ef.label}</Text>
                    </TouchableOpacity>
                  );
                })}
              </View>
            </View>
          )}

          {/* Music Picker Bottom Sheet (Full Search + Trending Auto-Load + Preview) */}
          {activePanel === 'music' && (() => {
            const q = musicSearchQuery.trim();
            const mergedBase = [
              ...(Array.isArray(availableSongs) ? availableSongs : []),
              ...fetchedSongs,
            ];
            const dedup = new Map<string, SongOption>();
            (q ? musicSearchResults : mergedBase).forEach((s, i) => {
              const key = String(s.id || `${s.title}_${s.artist}_${i}`);
              if (!dedup.has(key) && s?.title) dedup.set(key, s);
            });
            const listToShow = Array.from(dedup.values()).slice(0, 25);
            return (
              <View
                style={{
                  position: 'absolute',
                  left: 8,
                  right: 8,
                  bottom: 8,
                  height: '62%',
                  backgroundColor: 'rgba(20,20,24,0.96)',
                  borderRadius: 22,
                  padding: 14,
                  zIndex: 25,
                  borderWidth: 1,
                  borderColor: 'rgba(255,255,255,0.12)',
                }}
              >
                <View style={{ flexDirection: 'row', justifyContent: 'space-between', alignItems: 'center', marginBottom: 10 }}>
                  <Text style={{ color: '#fff', fontSize: 15, fontWeight: '800' }}>Add Sound</Text>
                  <View style={{ flexDirection: 'row', alignItems: 'center', gap: 12 }}>
                    {localSong ? (
                      <TouchableOpacity
                        onPress={() => {
                          stopStoryAudio();
                          setLocalSong(null);
                          onSelectSong?.(null);
                          showToast('Music removed');
                        }}
                      >
                        <Text style={{ color: '#F87171', fontSize: 12.5, fontWeight: '700' }}>Remove</Text>
                      </TouchableOpacity>
                    ) : null}
                    <TouchableOpacity
                      onPress={() => {
                        setActivePanel(null);
                      }}
                    >
                      <X size={20} color="#fff" />
                    </TouchableOpacity>
                  </View>
                </View>

                {/* Live Search Input */}
                <View
                  style={{
                    flexDirection: 'row',
                    alignItems: 'center',
                    backgroundColor: '#2C2C32',
                    borderRadius: 14,
                    paddingHorizontal: 12,
                    height: 40,
                    gap: 8,
                    marginBottom: 10,
                  }}
                >
                  <Search size={16} color="rgba(255,255,255,0.6)" />
                  <TextInput
                    value={musicSearchQuery}
                    onChangeText={setMusicSearchQuery}
                    placeholder="Search Hindi, Bollywood, Punjabi songs..."
                    placeholderTextColor="rgba(255,255,255,0.48)"
                    style={{
                      flex: 1,
                      color: '#fff',
                      fontSize: 13.5,
                      fontWeight: '600',
                      paddingVertical: 4,
                    }}
                  />
                  {musicSearchQuery ? (
                    <TouchableOpacity onPress={() => setMusicSearchQuery('')}>
                      <X size={16} color="rgba(255,255,255,0.7)" />
                    </TouchableOpacity>
                  ) : null}
                </View>

                {musicLoading && listToShow.length === 0 ? (
                  <View style={{ flex: 1, alignItems: 'center', justifyContent: 'center', gap: 8 }}>
                    <Loader2 size={24} color="#60A5FA" />
                    <Text style={{ color: 'rgba(255,255,255,0.68)', fontSize: 13 }}>Loading songs...</Text>
                  </View>
                ) : listToShow.length === 0 ? (
                  <View style={{ flex: 1, alignItems: 'center', justifyContent: 'center', paddingHorizontal: 16 }}>
                    <Text style={{ color: 'rgba(255,255,255,0.65)', fontSize: 13, textAlign: 'center' }}>
                      Koi song nahi mila. Dusra naam search karke dekho.
                    </Text>
                  </View>
                ) : (
                  <ScrollView style={{ flex: 1 }} contentContainerStyle={{ gap: 7, paddingBottom: 8 }}>
                    {listToShow.map((s, idx) => {
                      const active = localSong?.title && localSong.title === s.title && localSong.artist === s.artist;
                      const isPlaying = Boolean(s.audioUrl && previewPlayingUrl === s.audioUrl);
                      const art = s.coverUrl || s.cover || '';
                      return (
                        <TouchableOpacity
                          key={String(s.id || s.title || idx)}
                          onPress={() => {
                            setLocalSong(s);
                            onSelectSong?.(s);
                            if (s.audioUrl) {
                              stopStoryAudio();
                              try {
                                if (!audioRef.current) {
                                  audioRef.current = new window.Audio();
                                  audioRef.current.loop = true;
                                  audioRef.current.volume = 0.85;
                                }
                                audioRef.current.src = s.audioUrl;
                                audioRef.current.play().then(() => setPreviewPlayingUrl(s.audioUrl || null)).catch(() => {});
                              } catch {}
                            }
                            setActivePanel(null);
                            showToast(`Sound added: ${s.title || 'Music'}`);
                          }}
                          style={{
                            flexDirection: 'row',
                            alignItems: 'center',
                            gap: 10,
                            paddingHorizontal: 9,
                            paddingVertical: 8,
                            borderRadius: 13,
                            backgroundColor: active ? 'rgba(74,93,249,0.28)' : 'rgba(255,255,255,0.06)',
                            borderWidth: active ? 1 : 0,
                            borderColor: 'rgba(96,165,250,0.55)',
                          }}
                        >
                          {art ? (
                            <Image
                              source={{ uri: art }}
                              style={{ width: 42, height: 42, borderRadius: 8, backgroundColor: '#2A2A30' }}
                            />
                          ) : (
                            <View
                              style={{
                                width: 42,
                                height: 42,
                                borderRadius: 8,
                                backgroundColor: '#2A2A34',
                                alignItems: 'center',
                                justifyContent: 'center',
                              }}
                            >
                              <Music size={18} color="#60A5FA" />
                            </View>
                          )}
                          <View style={{ flex: 1 }}>
                            <Text style={{ color: '#fff', fontSize: 13.5, fontWeight: '700' }} numberOfLines={1}>
                              {s.title || 'Untitled Track'}
                            </Text>
                            <Text style={{ color: 'rgba(255,255,255,0.62)', fontSize: 11.5 }} numberOfLines={1}>
                              {[s.artist, s.duration].filter(Boolean).join(' · ') || 'Audio'}
                            </Text>
                          </View>
                          {s.audioUrl ? (
                            <TouchableOpacity
                              onPress={(e: any) => {
                                e?.stopPropagation?.();
                                toggleAudioPreview(s.audioUrl);
                              }}
                              hitSlop={{ top: 8, bottom: 8, left: 8, right: 8 }}
                              style={{
                                width: 32,
                                height: 32,
                                borderRadius: 16,
                                backgroundColor: isPlaying ? '#4A5DF9' : 'rgba(255,255,255,0.14)',
                                alignItems: 'center',
                                justifyContent: 'center',
                              }}
                            >
                              {isPlaying ? (
                                <Pause size={14} color="#fff" fill="#fff" />
                              ) : (
                                <Play size={14} color="#fff" fill="#fff" />
                              )}
                            </TouchableOpacity>
                          ) : null}
                          {active ? <Check size={17} color="#60A5FA" strokeWidth={2.6} /> : null}
                        </TouchableOpacity>
                      );
                    })}
                  </ScrollView>
                )}
              </View>
            );
          })()}

          {/* More Options Bottom Sheet */}
          {activePanel === 'more' && (
            <View
              style={{
                position: 'absolute',
                left: 10,
                right: 10,
                bottom: 10,
                backgroundColor: 'rgba(22,22,26,0.95)',
                borderRadius: 20,
                padding: 12,
                gap: 6,
                zIndex: 25,
                borderWidth: 1,
                borderColor: 'rgba(255,255,255,0.1)',
              }}
            >
              {media.mediaType === 'video' && (
                <TouchableOpacity
                  onPress={() => {
                    setMuted((m) => !m);
                    setActivePanel(null);
                  }}
                  style={{
                    flexDirection: 'row',
                    alignItems: 'center',
                    gap: 12,
                    paddingHorizontal: 12,
                    paddingVertical: 11,
                    borderRadius: 12,
                    backgroundColor: 'rgba(255,255,255,0.06)',
                  }}
                >
                  {muted ? <Volume2 size={18} color="#fff" /> : <VolumeX size={18} color="#fff" />}
                  <Text style={{ color: '#fff', fontSize: 14, fontWeight: '600' }}>
                    {muted ? 'Unmute video audio' : 'Mute video audio'}
                  </Text>
                </TouchableOpacity>
              )}
              {onPickFromGallery && (
                <TouchableOpacity
                  onPress={() => {
                    setActivePanel(null);
                    onPickFromGallery();
                  }}
                  style={{
                    flexDirection: 'row',
                    alignItems: 'center',
                    gap: 12,
                    paddingHorizontal: 12,
                    paddingVertical: 11,
                    borderRadius: 12,
                    backgroundColor: 'rgba(255,255,255,0.06)',
                  }}
                >
                  <Sparkles size={18} color="#fff" />
                  <Text style={{ color: '#fff', fontSize: 14, fontWeight: '600' }}>Choose another photo / video</Text>
                </TouchableOpacity>
              )}
              <TouchableOpacity
                onPress={handleClearEdits}
                style={{
                  flexDirection: 'row',
                  alignItems: 'center',
                  gap: 12,
                  paddingHorizontal: 12,
                  paddingVertical: 11,
                  borderRadius: 12,
                  backgroundColor: 'rgba(255,255,255,0.06)',
                }}
              >
                <Undo2 size={18} color="#fff" />
                <Text style={{ color: '#fff', fontSize: 14, fontWeight: '600' }}>Clear all edits</Text>
              </TouchableOpacity>
              <TouchableOpacity
                onPress={() => {
                  setActivePanel(null);
                  onClose();
                }}
                style={{
                  flexDirection: 'row',
                  alignItems: 'center',
                  gap: 12,
                  paddingHorizontal: 12,
                  paddingVertical: 11,
                  borderRadius: 12,
                  backgroundColor: 'rgba(239,68,68,0.14)',
                }}
              >
                <Trash2 size={18} color="#F87171" />
                <Text style={{ color: '#F87171', fontSize: 14, fontWeight: '700' }}>Discard story</Text>
              </TouchableOpacity>
            </View>
          )}
        </View>

        {/* Bottom Action Bar — exact match to screenshots */}
        <View
          style={{
            flexDirection: 'row',
            alignItems: 'center',
            gap: 10,
            paddingHorizontal: 12,
            paddingTop: 12,
            paddingBottom: 6,
            backgroundColor: '#000',
          }}
        >
          {/* Your story pill */}
          <TouchableOpacity
            activeOpacity={0.82}
            onPress={() => {
              setAudience('everyone');
              handlePublish('everyone');
            }}
            style={{
              flex: 1,
              height: 48,
              borderRadius: 24,
              backgroundColor: '#262628',
              flexDirection: 'row',
              alignItems: 'center',
              paddingHorizontal: 12,
              gap: 9,
              borderWidth: audience === 'everyone' ? 0 : 0,
            }}
          >
            {userAvatar ? (
              <Image
                source={{ uri: userAvatar }}
                style={{ width: 28, height: 28, borderRadius: 14, backgroundColor: '#3A3A3C' }}
              />
            ) : (
              <View
                style={{
                  width: 28,
                  height: 28,
                  borderRadius: 14,
                  backgroundColor: '#FE2C55',
                  alignItems: 'center',
                  justifyContent: 'center',
                }}
              >
                <Text style={{ color: '#fff', fontSize: 12, fontWeight: '800' }}>{avatarInitial}</Text>
              </View>
            )}
            <Text style={{ color: '#fff', fontSize: 14.5, fontWeight: '700', flexShrink: 1 }} numberOfLines={1}>
              Your story
            </Text>
          </TouchableOpacity>

          {/* Close Friends pill */}
          <TouchableOpacity
            activeOpacity={0.82}
            onPress={() => {
              setAudience('close_friends');
              handlePublish('close_friends');
            }}
            style={{
              flex: 1,
              height: 48,
              borderRadius: 24,
              backgroundColor: '#262628',
              flexDirection: 'row',
              alignItems: 'center',
              paddingHorizontal: 12,
              gap: 9,
            }}
          >
            <View
              style={{
                width: 28,
                height: 28,
                borderRadius: 14,
                backgroundColor: '#16A34A',
                alignItems: 'center',
                justifyContent: 'center',
              }}
            >
              <Star size={16} color="#fff" fill="#fff" strokeWidth={1.8} />
            </View>
            <Text style={{ color: '#fff', fontSize: 14.5, fontWeight: '700', flexShrink: 1 }} numberOfLines={1}>
              Close Friends
            </Text>
          </TouchableOpacity>

          {/* Blue forward share button */}
          <TouchableOpacity
            activeOpacity={0.85}
            onPress={() => handlePublish(audience)}
            style={{
              width: 48,
              height: 48,
              borderRadius: 24,
              backgroundColor: '#4A5DF9',
              alignItems: 'center',
              justifyContent: 'center',
            }}
            accessibilityLabel="Share story"
          >
            <ChevronRight size={24} color="#fff" strokeWidth={2.6} />
          </TouchableOpacity>
        </View>
      </View>
    </Modal>
  );
}
