import { useEffect, useRef } from 'react';
import maplibregl from 'maplibre-gl';
import 'maplibre-gl/dist/maplibre-gl.css';
import { PANEL_CONFIG } from '../config';
import { tr } from '../i18n/tr';
import type { IncidentSummary } from '../types';
import { createCirclePolygonCoords } from '../utils/panelLogic';

interface IncidentMapProps {
  incidents: IncidentSummary[];
  selectedId: string | null;
  onSelect: (id: string) => void;
}

/**
 * Faz 4 B1/B2 — MapLibre GL haritası (OSM karo kaynağı config'ten gelir).
 * Konum ASLA tek nokta olarak sunulmaz: yaklaşık konum + doğruluk yarıçapı DAİRESİ çizilir.
 * WebGL desteklemeyen test/headless ortamlarda erişilebilir SVG/liste yedek görünümüne düşer.
 */
export function IncidentMap({ incidents, selectedId, onSelect }: IncidentMapProps) {
  const containerRef = useRef<HTMLDivElement | null>(null);
  const mapRef = useRef<maplibregl.Map | null>(null);

  useEffect(() => {
    const el = containerRef.current;
    if (!el || mapRef.current) return;
    // jsdom veya WebGL olmayan ortamlarda sessizce yedek katmana geç
    const canvas = document.createElement('canvas');
    const hasWebGl = Boolean(canvas.getContext('webgl') || canvas.getContext('webgl2'));
    if (!hasWebGl) return;

    try {
      const map = new maplibregl.Map({
        container: el,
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

      map.on('load', () => {
        map.addSource('incident-circles', {
          type: 'geojson',
          data: { type: 'FeatureCollection', features: [] }
        });
        map.addLayer({
          id: 'incident-circles-fill',
          type: 'fill',
          source: 'incident-circles',
          paint: {
            'fill-color': ['case', ['get', 'selected'], '#0f4c81', '#b45309'],
            'fill-opacity': 0.25
          }
        });
        map.addLayer({
          id: 'incident-circles-outline',
          type: 'line',
          source: 'incident-circles',
          paint: {
            'line-color': ['case', ['get', 'selected'], '#0f4c81', '#92400e'],
            'line-width': 2
          }
        });
        map.on('click', 'incident-circles-fill', (e) => {
          const id = e.features?.[0]?.properties?.incident_id as string | undefined;
          if (id) onSelect(id);
        });
      });

      mapRef.current = map;
      return () => {
        map.remove();
        mapRef.current = null;
      };
    } catch {
      // WebGL init failed; fallback UI below remains accessible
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
              i.accuracy_radius_meters ?? 50
            )
          ]
        }
      }));

    src.setData({ type: 'FeatureCollection', features });
    const sel = incidents.find((i) => i.incident_id === selectedId);
    if (sel && sel.approx_lat != null && sel.approx_lon != null) {
      map.easeTo({ center: [sel.approx_lon, sel.approx_lat], zoom: 14, duration: 400 });
    }
  }, [incidents, selectedId]);

  return (
    <section aria-label="Yaklaşık Konum ve Doğruluk Yarıçapı Haritası">
      <div className="map-container" ref={containerRef} data-testid="incident-map">
        <div
          style={{
            position: 'absolute',
            bottom: 8,
            left: 8,
            right: 8,
            zIndex: 5,
            background: 'var(--surface)',
            border: '1px solid var(--border)',
            borderRadius: 6,
            padding: '6px 10px',
            display: 'flex',
            flexWrap: 'wrap',
            gap: 8,
            alignItems: 'center',
            justifyContent: 'space-between'
          }}
        >
          <span style={{ fontSize: 13, fontWeight: 600 }}>{tr.approxLocationWarning}</span>
          <div style={{ display: 'flex', gap: 6, flexWrap: 'wrap' }}>
            {incidents.map((inc) => (
              <button
                key={inc.incident_id}
                type="button"
                className="btn-secondary"
                data-testid={`map-cluster-${inc.incident_id}`}
                aria-pressed={inc.incident_id === selectedId}
                onClick={() => onSelect(inc.incident_id)}
                style={{
                  padding: '3px 8px',
                  fontSize: 12,
                  borderColor: inc.incident_id === selectedId ? 'var(--accent)' : undefined
                }}
              >
                ◯ {inc.incident_id} ({inc.device_count} cihaz, ±{inc.accuracy_radius_meters ?? 50} m)
              </button>
            ))}
          </div>
        </div>
      </div>
    </section>
  );
}
