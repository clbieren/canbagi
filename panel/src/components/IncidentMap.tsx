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
 * Faz 4.1 E1/E2 + Faz 4.2 A1/A2 — MapLibre GL haritası:
 * - ResizeObserver ile map.resize() (1440x900 ve 1024x768'de tam kapsayıcı genişliği ±2 px).
 * - Her zoom düzeyinde görünür >=14 px işaret noktası + gerçek metre doğruluk dairesi.
 * - Olay seçilince doğruluk dairesine fitBounds (zoom 15..18, animasyonlu).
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

      // Faz 4.2 A1: Kapsayıcı boyutu değiştiğinde ve ilk yerleşimde map.resize() zorla
      let ro: ResizeObserver | null = null;
      if (typeof ResizeObserver !== 'undefined') {
        ro = new ResizeObserver(() => {
          map.resize();
        });
        ro.observe(el);
      }
      const rafId = window.requestAnimationFrame(() => map.resize());

      map.on('load', () => {
        map.resize();
        setMapLoaded(true);
        map.addSource('incident-circles', {
          type: 'geojson',
          data: { type: 'FeatureCollection', features: [] }
        });
        map.addSource('incident-points', {
          type: 'geojson',
          data: { type: 'FeatureCollection', features: [] }
        });
        map.addLayer({
          id: 'incident-circles-fill',
          type: 'fill',
          source: 'incident-circles',
          paint: {
            'fill-color': ['case', ['get', 'selected'], '#0f4c81', '#d97706'],
            'fill-opacity': ['case', ['get', 'selected'], 0.38, 0.22]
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
        // Faz 4.2 A2: Her zoom düzeyinde görünür işaret (en az 14 px çap: r=7px diğer, r=9px seçili)
        map.addLayer({
          id: 'incident-points-marker',
          type: 'circle',
          source: 'incident-points',
          paint: {
            'circle-radius': ['case', ['get', 'selected'], 9, 7],
            'circle-color': ['case', ['get', 'selected'], '#0f4c81', '#d97706'],
            'circle-stroke-color': '#ffffff',
            'circle-stroke-width': 2
          }
        });

        const handlePick = (e: maplibregl.MapLayerMouseEvent) => {
          const id = e.features?.[0]?.properties?.incident_id as string | undefined;
          if (id) onSelect(id);
        };
        map.on('click', 'incident-circles-fill', handlePick);
        map.on('click', 'incident-points-marker', handlePick);

        // Faz 8 B5: Test zoom yardımcısı YALNIZCA geliştirme (DEV) ortamında tanımlanır; üretim derlemesinde bulunmaz.
        if (import.meta.env.DEV) {
          (window as unknown as { __canbagiSetZoom?: (z: number) => void }).__canbagiSetZoom = (z: number) => {
            map.jumpTo({ zoom: z });
          };
        }
      });

      map.on('error', () => {
        setTileError(true);
        setMapLoaded(true);
      });

      mapRef.current = map;
      return () => {
        window.cancelAnimationFrame(rafId);
        ro?.disconnect();
        if (import.meta.env.DEV) {
          delete (window as unknown as { __canbagiSetZoom?: (z: number) => void }).__canbagiSetZoom;
        }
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
    map.resize();
    const circleSrc = map.getSource('incident-circles') as maplibregl.GeoJSONSource | undefined;
    const pointSrc = map.getSource('incident-points') as maplibregl.GeoJSONSource | undefined;
    if (!circleSrc || !pointSrc) return;

    const geoIncidents = incidents.filter((i) => i.approx_lat != null && i.approx_lon != null);
    const circleFeatures = geoIncidents.map((i) => ({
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
            Math.max(i.accuracy_radius_meters ?? 50, 10)
          )
        ]
      }
    }));

    const pointFeatures = geoIncidents.map((i) => ({
      type: 'Feature' as const,
      properties: {
        incident_id: i.incident_id,
        selected: i.incident_id === selectedId
      },
      geometry: {
        type: 'Point' as const,
        coordinates: [i.approx_lon as number, i.approx_lat as number]
      }
    }));

    circleSrc.setData({ type: 'FeatureCollection', features: circleFeatures });
    pointSrc.setData({ type: 'FeatureCollection', features: pointFeatures });

    // Faz 4.2 A2: Seçili olayın doğruluk dairesine fitBounds (zoom 15..18, animasyonlu)
    const sel = geoIncidents.find((i) => i.incident_id === selectedId);
    if (sel && sel.approx_lat != null && sel.approx_lon != null) {
      const coords = createCirclePolygonCoords(
        sel.approx_lat,
        sel.approx_lon,
        Math.max(sel.accuracy_radius_meters ?? 50, 10)
      );
      const bounds = coords.reduce(
        (b, c) => b.extend(c as [number, number]),
        new maplibregl.LngLatBounds(coords[0], coords[0])
      );
      map.fitBounds(bounds, { padding: 80, maxZoom: 18, duration: 250 });
      map.once('moveend', () => {
        if (map.getZoom() < 15) {
          map.easeTo({ center: [sel.approx_lon as number, sel.approx_lat as number], zoom: 15, duration: 150 });
        }
      });
    }
  }, [incidents, selectedId, mapLoaded]);

  return (
    <section aria-label="Yaklaşık Konum ve Doğruluk Yarıçapı Haritası" style={{ display: 'flex', flexDirection: 'column', gap: 8, minWidth: 0 }}>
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
          <strong>● İşaret = olay merkezi</strong> · <strong>◯ Daire = bildirilen doğruluk yarıçapı</strong> (mavi: seçili olay, turuncu: diğer olaylar)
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
