import { useEffect, useRef, useState } from 'react';
import maplibregl from 'maplibre-gl';
import 'maplibre-gl/dist/maplibre-gl.css';
import { PANEL_CONFIG } from '../config';
import type { IncidentSummary } from '../types';
import { createCirclePolygonCoords } from '../utils/panelLogic';

interface IncidentMapProps {
  incidents: IncidentSummary[];
  selectedId: string | null;
  onSelect: (id: string) => void;
}

/**
 * Faz 4.1 E1 & E2 — MapLibre GL haritası:
 * - Bölünmüş görünümde en az 60vh (min 480px) yükseklik.
 * - Haritanın üstüne binen radyo/buton listesi YOKTUR; harita altında kapalı <details> içindedir.
 * - Ölçek çubuğu (ScaleControl) + "Daire = bildirilen doğruluk yarıçapı" göstergesi.
 * - Yüklenirken iskelet + "Harita yükleniyor"; karo hatasında "Harita karoları yüklenemedi; liste kullanılabilir".
 */
export function IncidentMap({ incidents, selectedId, onSelect }: IncidentMapProps) {
  const containerRef = useRef<HTMLDivElement | null>(null);
  const mapRef = useRef<maplibregl.Map | null>(null);
  const [mapLoaded, setMapLoaded] = useState(false);
  const [tileError, setTileError] = useState(false);
  const [webglAvailable, setWebglAvailable] = useState(true);

  useEffect(() => {
    const el = containerRef.current;
    if (!el || mapRef.current) return;
    const canvas = document.createElement('canvas');
    const hasWebGl = Boolean(canvas.getContext('webgl') || canvas.getContext('webgl2'));
    if (!hasWebGl) {
      setWebglAvailable(false);
      setMapLoaded(true);
      return;
    }

    try {
      const map = new maplibregl.Map({
        container: el,
        preserveDrawingBuffer: true,
        style: {
          version: 8,
          sources: {
            osm: {
              type: 'raster',
              tiles: [PANEL_CONFIG.mapTileUrl],
              tileSize: 256,
              attribution: PANEL_CONFIG.mapAttribution
            }
          },
          layers: [{ id: 'osm-tiles', type: 'raster', source: 'osm' }]
        },
        center: PANEL_CONFIG.defaultCenter,
        zoom: PANEL_CONFIG.defaultZoom
      });

      map.addControl(new maplibregl.ScaleControl({ maxWidth: 120, unit: 'metric' }), 'bottom-left');
      map.addControl(new maplibregl.NavigationControl({ showCompass: false }), 'top-right');

      map.on('load', () => {
        setMapLoaded(true);
        map.addSource('incident-circles', {
          type: 'geojson',
          data: { type: 'FeatureCollection', features: [] }
        });
        map.addLayer({
          id: 'incident-circles-fill',
          type: 'fill',
          source: 'incident-circles',
          paint: {
            'fill-color': ['case', ['get', 'selected'], '#0f4c81', '#d97706'],
            'fill-opacity': ['case', ['get', 'selected'], 0.42, 0.25]
          }
        });
        map.addLayer({
          id: 'incident-circles-outline',
          type: 'line',
          source: 'incident-circles',
          paint: {
            'line-color': ['case', ['get', 'selected'], '#0f4c81', '#92400e'],
            'line-width': ['case', ['get', 'selected'], 3, 2]
          }
        });
        map.on('click', 'incident-circles-fill', (e) => {
          const id = e.features?.[0]?.properties?.incident_id as string | undefined;
          if (id) onSelect(id);
        });
      });

      map.on('error', () => {
        setTileError(true);
        setMapLoaded(true);
      });

      mapRef.current = map;
      return () => {
        map.remove();
        mapRef.current = null;
      };
    } catch {
      setWebglAvailable(false);
      setMapLoaded(true);
    }
  }, [onSelect]);

  useEffect(() => {
    const map = mapRef.current;
    if (!map || !map.isStyleLoaded()) return;
    const src = map.getSource('incident-circles') as maplibregl.GeoJSONSource | undefined;
    if (!src) return;

    const features = incidents
      .filter((i) => i.approx_lat != null && i.approx_lon != null)
      .map((i) => ({
        type: 'Feature' as const,
        properties: {
          incident_id: i.incident_id,
          selected: i.incident_id === selectedId,
          device_count: i.device_count
        },
        geometry: {
          type: 'Polygon' as const,
          coordinates: [
            createCirclePolygonCoords(
              i.approx_lat as number,
              i.approx_lon as number,
              Math.max(i.accuracy_radius_meters ?? 50, 25)
            )
          ]
        }
      }));

    src.setData({ type: 'FeatureCollection', features });
    const sel = incidents.find((i) => i.incident_id === selectedId);
    if (sel && sel.approx_lat != null && sel.approx_lon != null) {
      map.easeTo({ center: [sel.approx_lon, sel.approx_lat], zoom: 15, duration: 250 });
    }
  }, [incidents, selectedId, mapLoaded]);

  return (
    <section aria-label="Yaklaşık Konum ve Doğruluk Yarıçapı Haritası" style={{ display: 'flex', flexDirection: 'column', gap: 8 }}>
      {tileError && (
        <div className="banner-warn" role="alert" data-testid="map-tile-error" style={{ borderRadius: 6 }}>
          Harita karoları yüklenemedi; liste kullanılabilir.
        </div>
      )}

      <div className="map-container" ref={containerRef} data-testid="incident-map">
        {!mapLoaded && (
          <div className="map-skeleton" data-testid="map-loading" aria-live="polite">
            Harita yükleniyor…
          </div>
        )}
        {!webglAvailable && (
          <div className="map-skeleton" data-testid="map-webgl-fallback">
            WebGL kullanılamıyor; aşağıdaki alternatif liste ve sol olay listesi kullanılabilir.
          </div>
        )}
      </div>

      <div className="map-legend-bar" data-testid="map-legend">
        <span>
          <strong>◯ Daire = bildirilen doğruluk yarıçapı</strong> (mavi: seçili olay, turuncu: diğer olaylar)
        </span>
        <span>Kümeler: {incidents.length}</span>
      </div>

      <details className="detail-card" data-testid="map-alt-list" style={{ padding: '8px 12px' }}>
        <summary style={{ cursor: 'pointer', fontWeight: 600 }}>
          Haritaya alternatif liste ({incidents.length} olay)
        </summary>
        <ul style={{ listStyle: 'none', padding: 0, margin: '8px 0 0 0', display: 'flex', flexWrap: 'wrap', gap: 6 }}>
          {incidents.map((inc) => (
            <li key={inc.incident_id}>
              <button
                type="button"
                className="btn-secondary"
                data-testid={`map-cluster-${inc.incident_id}`}
                aria-pressed={inc.incident_id === selectedId}
                onClick={() => onSelect(inc.incident_id)}
                style={{
                  padding: '4px 8px',
                  fontSize: 13,
                  borderColor: inc.incident_id === selectedId ? 'var(--accent)' : undefined
                }}
              >
                ◯ {inc.incident_id} ({inc.device_count} cihaz, ±{inc.accuracy_radius_meters ?? 50} m)
              </button>
            </li>
          ))}
        </ul>
      </details>
    </section>
  );
}
