import { describe, expect, it, vi } from 'vitest';
import { render, screen } from '@testing-library/react';
import axe from 'axe-core';
import { TrustBadge } from '../components/TrustBadge';
import { IncidentDetailPanel } from '../components/IncidentDetailPanel';
import {
  buildIncidentGeoJson,
  canMutateIncidentStatus,
  canViewAuditLog,
  computeSignalAge,
  formatDevicesAndPeople,
  getTrustVisualMeta
} from '../utils/panelLogic';
import type { IncidentDetail } from '../types';

const sampleDetail: IncidentDetail = {
  incident: {
    incident_id: 'inc-test01',
    status: 'aranıyor',
    device_count: 3,
    people_count: 5,
    min_battery_percent: 22,
    oldest_signal_epoch_sec: 1760000000,
    newest_signal_epoch_sec: 1760000000,
    independent_observer_count: 2,
    trust_score: 78,
    trust_level: 'Yüksek',
    trust_reasons: ['imza geçerli (+35)', 'kayıtlı cihaz ≥24s (+20)', 'bağımsız gözlemci sayısı=2 (+25)'],
    inconsistent_sighting: false,
    unregistered_device: false,
    is_auto_triggered: true,
    approx_lat: 38.51,
    approx_lon: 35.51,
    accuracy_radius_meters: 25,
    status_history: [
      {
        status: 'aranıyor',
        note: '<script>alert("xss")</script> <b>test</b>',
        actor_id: 'op1',
        changed_at_epoch_sec: 1760000100
      }
    ]
  },
  members: [
    {
      device_id_hex: '0102030405060708',
      message_id_hex: 'aabbcc',
      seq: 1,
      active: true,
      people_count: 3,
      battery_percent: 22,
      reconstructed_epoch_sec: 1760000000,
      trust_score: 78,
      trust_level: 'Yüksek'
    }
  ],
  sightings: []
};

describe('Panel Güvenlik ve Karar Destek Mantığı (B1/B4)', () => {
  it('yaşlanma ve BAYAT eşiğini doğru hesaplar ve görsel olarak soldurur', () => {
    const fresh = computeSignalAge(1760000000, 1760000000 + 12 * 60, 25, 30);
    expect(fresh.minutesAgo).toBe(12);
    expect(fresh.label).toBe('12 dk önce, ±25 m');
    expect(fresh.isStale).toBe(false);
    expect(fresh.fadeOpacity).toBe(1);

    const stale = computeSignalAge(1760000000, 1760000000 + 45 * 60, 25, 30);
    expect(stale.isStale).toBe(true);
    expect(stale.fadeOpacity).toBeLessThan(0.8);
  });

  it('cihaz sayısı ve kişi sayısını KESİNLİKLE ayrı biçimlendirir', () => {
    const text = formatDevicesAndPeople(3, 5);
    expect(text).toBe('3 cihaz, bildirilen toplam 5 kişi');
    expect(text).not.toContain('8');
  });

  it('güven rozetini renk + metin + simge ile sunar ve gerekçe listesini gösterir', () => {
    const high = getTrustVisualMeta('Yüksek');
    expect(high.icon).toBe('✓');
    const unv = getTrustVisualMeta('Doğrulanmamış');
    expect(unv.icon).toBe('?');

    render(
      <TrustBadge
        level="Orta"
        score={55}
        reasons={['imza geçerli (+35)', 'kayıtlı cihaz ≥24s (+20)']}
        showReasons
      />
    );
    expect(screen.getByTestId('trust-badge')).toHaveTextContent('◐Orta (55)');
    expect(screen.getByText('Neden bu seviye?')).toBeInTheDocument();
  });

  it('RBAC: viewer durum değiştiremez ve denetim kaydını göremez', () => {
    expect(canMutateIncidentStatus('viewer')).toBe(false);
    expect(canMutateIncidentStatus('operator')).toBe(true);
    expect(canMutateIncidentStatus('admin')).toBe(true);
    expect(canViewAuditLog('viewer')).toBe(false);
    expect(canViewAuditLog('operator')).toBe(false);
    expect(canViewAuditLog('admin')).toBe(true);
  });

  it('olay ayrıntısında XSS script enjeksiyonunu kaçışlı gösterir, viewer için durum düğmesini gizler ve axe ihlali 0 olur', async () => {
    const { container } = render(
      <IncidentDetailPanel
        detail={sampleDetail}
        role="viewer"
        nowEpochSec={1760000000 + 40 * 60}
        onStatusChange={vi.fn()}
      />
    );
    // Sabit yaklaşık konum uyarısı ve BAYAT + otomatik tetik rozeti
    expect(screen.getByText('Konum yaklaşık; doğrulama saha ekibine aittir.')).toBeInTheDocument();
    expect(screen.getByText('BAYAT')).toBeInTheDocument();
    expect(screen.getByText('otomatik tetik')).toBeInTheDocument();
    expect(screen.getByText('3 cihaz, bildirilen toplam 5 kişi')).toBeInTheDocument();

    // Viewer rolünde durum güncelleme düğmesi GİZLİDİR
    expect(screen.queryByTestId('btn-open-status-modal')).not.toBeInTheDocument();
    expect(screen.getByTestId('viewer-readonly-notice')).toBeInTheDocument();

    // XSS: <script> metin olarak kaçışlı görünür, DOM'da <script> elementi oluşmaz!
    expect(container.querySelector('script')).toBeNull();
    expect(screen.getByTestId('status-history-list').textContent).toContain('<script>alert("xss")</script>');

    // GeoJSON çıktısı tek nokta değil Polygon (doğruluk dairesi) içerir
    const geo = JSON.parse(buildIncidentGeoJson(sampleDetail));
    expect(geo.features[0].geometry.type).toBe('Polygon');

    // axe-core erişilebilirlik kontrolü: 0 ihlal!
    const axeResults = await axe.run(container);
    expect(axeResults.violations).toHaveLength(0);
  });
});
