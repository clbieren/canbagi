import type { IncidentDetail, IncidentSummary, OperatorRole, TrustLevelLabel } from '../types';

export interface SignalAgeInfo {
  minutesAgo: number;
  label: string;
  isStale: boolean;
  fadeOpacity: number;
}

/**
 * Konum/sinyal yaşını hesaplar, "12 dk önce, ±25 m" biçiminde gösterir ve
 * eşik aşıldığında görsel solma + BAYAT etiketi üretir.
 */
export function computeSignalAge(
  newestEpochSec: number,
  nowEpochSec: number,
  accuracyRadiusMeters: number | null,
  staleThresholdMinutes: number
): SignalAgeInfo {
  const diffSec = Math.max(0, nowEpochSec - newestEpochSec);
  const minutesAgo = Math.floor(diffSec / 60);
  const accPart = accuracyRadiusMeters != null ? `, ±${accuracyRadiusMeters} m` : '';
  const ageText =
    minutesAgo < 60
      ? `${minutesAgo} dk önce${accPart}`
      : `${Math.floor(minutesAgo / 60)} sa ${minutesAgo % 60} dk önce${accPart}`;

  const isStale = minutesAgo >= staleThresholdMinutes;
  const fadeOpacity = isStale ? 0.68 : minutesAgo >= staleThresholdMinutes / 2 ? 0.85 : 1;
  return { minutesAgo, label: ageText, isStale, fadeOpacity };
}

/**
 * Cihaz sayısı ve bildirilen kişi sayısını KESİNLİKLE ayrı biçimlendirir.
 */
export function formatDevicesAndPeople(deviceCount: number, peopleCount: number): string {
  return `${deviceCount} cihaz, bildirilen toplam ${peopleCount} kişi`;
}

export function formatTriageTagLabel(code: string): string {
  switch (code) {
    case 'YARALI':
      return 'Yaralı var';
    case 'COCUK_YASLI':
      return 'Çocuk / yaşlı';
    case 'ILAC':
      return 'İlaç gerekli';
    default:
      return code;
  }
}

export interface TrustVisualMeta {
  level: TrustLevelLabel;
  icon: string;
  cssClass: string;
  ariaLabel: string;
}

/**
 * Güven seviyesini yalnızca renkle değil, renk + metin + simge ile sunar.
 */
export function getTrustVisualMeta(level: TrustLevelLabel): TrustVisualMeta {
  switch (level) {
    case 'Yüksek':
      return { level, icon: '✓', cssClass: 'trust-high', ariaLabel: 'Güven seviyesi: Yüksek' };
    case 'Orta':
      return { level, icon: '◐', cssClass: 'trust-medium', ariaLabel: 'Güven seviyesi: Orta' };
    case 'Düşük':
      return { level, icon: '△', cssClass: 'trust-low', ariaLabel: 'Güven seviyesi: Düşük' };
    case 'Doğrulanmamış':
    default:
      return {
        level: 'Doğrulanmamış',
        icon: '?',
        cssClass: 'trust-unverified',
        ariaLabel: 'Güven seviyesi: Doğrulanmamış Sinyal'
      };
  }
}

export function canMutateIncidentStatus(role: OperatorRole): boolean {
  return role === 'operator' || role === 'admin';
}

export function canViewAuditLog(role: OperatorRole): boolean {
  return role === 'admin';
}

/**
 * Faz 4.2 A3 — Olay güven seviyesinin türetim kuralını açıkça metne döker.
 */
export function formatIncidentTrustRule(deviceCount: number, lowTrustMemberCount = 0): string {
  if (lowTrustMemberCount > 0) {
    return `Olay güveni: en güvenilir üyeye göre (${deviceCount} üyeden ${lowTrustMemberCount}'i Düşük)`;
  }
  return `Olay güveni: en güvenilir üyeye göre (${deviceCount} üye)`;
}

/**
 * Faz 4.2 A4 — "Doğrulanmamış" kartlar için güven gerekçelerinden kısa neden etiketi türetir.
 */
export function deriveUnverifiedCardReason(inc: IncidentSummary): string | null {
  if (inc.trust_level !== 'Doğrulanmamış') return null;
  const joined = (inc.trust_reasons ?? []).join(' ').toLowerCase();
  if (inc.unregistered_device || joined.includes('kayıtsız')) return 'Kayıtsız cihaz';
  if (inc.inconsistent_sighting || joined.includes('tutarsız')) return 'Tutarsız gözlemci';
  if (inc.independent_observer_count <= 1) return 'Tek gözlem';
  return 'Doğrulama yetersiz';
}

/**
 * Yaklaşık merkez ve doğruluk yarıçapından GeoJSON dairesel çokgen oluşturur.
 */
export function createCirclePolygonCoords(
  lat: number,
  lon: number,
  radiusMeters: number,
  steps = 32
): [number, number][] {
  const coords: [number, number][] = [];
  const earthRadius = 6371000;
  const latRad = (lat * Math.PI) / 180;
  const dLat = (radiusMeters / earthRadius) * (180 / Math.PI);
  const dLon = dLat / Math.max(Math.cos(latRad), 0.1);
  for (let i = 0; i <= steps; i++) {
    const angle = (i / steps) * 2 * Math.PI;
    coords.push([lon + dLon * Math.cos(angle), lat + dLat * Math.sin(angle)]);
  }
  return coords;
}

export function buildIncidentGeoJson(detail: IncidentDetail): string {
  const inc = detail.incident;
  const features: object[] = [];
  if (inc.approx_lat != null && inc.approx_lon != null) {
    const radius = inc.accuracy_radius_meters ?? 50;
    features.push({
      type: 'Feature',
      properties: {
        incident_id: inc.incident_id,
        status: inc.status,
        device_count: inc.device_count,
        people_count: inc.people_count,
        trust_level: inc.trust_level,
        trust_score: inc.trust_score,
        accuracy_radius_meters: radius,
        warning: 'Konum yaklaşık; doğrulama saha ekibine aittir.'
      },
      geometry: {
        type: 'Polygon',
        coordinates: [createCirclePolygonCoords(inc.approx_lat, inc.approx_lon, radius)]
      }
    });
  }
  return JSON.stringify({ type: 'FeatureCollection', features }, null, 2);
}
