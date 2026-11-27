/**
 * Faz 4 Panel yapılandırması.
 * OSM karo sunucusu geliştirme/test içindir; üretimde OSM kullanım politikasına uygun
 * kendi karo sunucunuzun URL'si VITE_MAP_TILE_URL ile verilmelidir.
 */
export const PANEL_CONFIG = {
  apiBase: import.meta.env.VITE_API_BASE || '',
  mapTileUrl:
    import.meta.env.VITE_MAP_TILE_URL || 'https://tile.openstreetmap.org/{z}/{x}/{y}.png',
  mapAttribution: '© OpenStreetMap katılımcıları (üretimde yerel karo sunucusu önerilir)',
  // "başlangıç hipotezi" — sinyal bayatlama eşiği (dakika)
  staleThresholdMinutes: Number(import.meta.env.VITE_STALE_THRESHOLD_MIN || 30),
  defaultCenter: [35.5, 38.5] as [number, number], // Sentetik kurgusal bölge (Ankara dışı)
  defaultZoom: 11
};
