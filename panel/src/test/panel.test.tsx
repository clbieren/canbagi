import { describe, expect, it, vi } from 'vitest';
import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import axe from 'axe-core';
import { TrustBadge } from '../components/TrustBadge';
import { IncidentDetailPanel } from '../components/IncidentDetailPanel';
import { StatusUpdateModal } from '../components/StatusUpdateModal';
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
        note: '<script>alert("xss")</script> <img src=x onerror=alert(1)>',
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
    },
    {
      device_id_hex: '1112131415161718',
      message_id_hex: 'ddeeff',
      seq: 0,
      active: true,
      people_count: 2,
      battery_percent: 65,
      reconstructed_epoch_sec: 1760000000,
      trust_score: 55,
      trust_level: 'Orta'
    }
  ],
  sightings: [
    {
      observer_device_id_prefix: 'abc123',
      rssi_avg_dbm: -70,
      sample_count: 4,
      reconstructed_epoch_sec: 1760000020,
      inconsistent: false
    }
  ]
};

describe('Panel Güvenlik ve Karar Destek Mantığı (Faz 4.1 A2 / E4)', () => {
  it('yaşlanma ve BAYAT eşiğini doğru hesaplar ve görsel olarak soldurur', () => {
    const fresh = computeSignalAge(1760000000, 1760000000 + 12 * 60, 25, 30);
    expect(fresh.minutesAgo).toBe(12);
    expect(fresh.label).toBe('12 dk önce, ±25 m');
    expect(fresh.isStale).toBe(false);
    expect(fresh.fadeOpacity).toBe(1);

    const stale = computeSignalAge(1760000000, 1760000000 + 90 * 60, 25, 30);
    expect(stale.isStale).toBe(true);
    expect(stale.label).toBe('1 sa 30 dk önce, ±25 m');
    expect(stale.fadeOpacity).toBeLessThan(0.8);
  });

  it('cihaz sayısı ve kişi sayısını KESİNLİKLE ayrı biçimlendirir', () => {
    const text = formatDevicesAndPeople(3, 5);
    expect(text).toBe('3 cihaz, bildirilen toplam 5 kişi');
    expect(text).not.toContain('8');
  });

  it('güven rozetini renk + metin + simge ile sunar ve gerekçe listesini gösterir (P2, P5, P7)', () => {
    const high = getTrustVisualMeta('Yüksek');
    expect(high.icon).toBe('✓');
    const low = getTrustVisualMeta('Düşük');
    expect(low.icon).toBe('△');
    const unv = getTrustVisualMeta('Doğrulanmamış');
    expect(unv.icon).toBe('?');
    expect(unv.ariaLabel).toContain('Doğrulanmamış Sinyal');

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
    expect(screen.getByText('imza geçerli (+35)')).toBeInTheDocument();
  });

  it('RBAC: viewer durum değiştiremez ve denetim kaydını göremez (P4)', () => {
    expect(canMutateIncidentStatus('viewer')).toBe(false);
    expect(canMutateIncidentStatus('operator')).toBe(true);
    expect(canMutateIncidentStatus('admin')).toBe(true);
    expect(canViewAuditLog('viewer')).toBe(false);
    expect(canViewAuditLog('operator')).toBe(false);
    expect(canViewAuditLog('admin')).toBe(true);
  });

  it('olay ayrıntısında XSS kaçışlı gösterilir, pil özeti üyelerin en düşüğüne eşittir, viewer düğmesi gizlidir ve axe=0', async () => {
    const { container } = render(
      <IncidentDetailPanel
        detail={sampleDetail}
        role="viewer"
        nowEpochSec={1760000000 + 40 * 60}
        onStatusChange={vi.fn()}
      />
    );
    expect(screen.getByText('Konum yaklaşık; doğrulama saha ekibine aittir.')).toBeInTheDocument();
    expect(screen.getByText('BAYAT')).toBeInTheDocument();
    expect(screen.getByText('otomatik tetik')).toBeInTheDocument();
    expect(screen.getByText('3 cihaz, bildirilen toplam 5 kişi')).toBeInTheDocument();
    // E4: Özet pil değeri (%22), üyelerin en düşüğüne (%22 vs %65) eşittir
    expect(container.textContent).toContain('Pil: %22');

    expect(screen.queryByTestId('btn-open-status-modal')).not.toBeInTheDocument();
    expect(screen.getByTestId('viewer-readonly-notice')).toBeInTheDocument();

    expect(container.querySelector('script')).toBeNull();
    expect(container.querySelector('img')).toBeNull();
    expect(screen.getByTestId('status-history-list').textContent).toContain('<script>alert("xss")</script>');

    const geo = JSON.parse(buildIncidentGeoJson(sampleDetail));
    expect(geo.features[0].geometry.type).toBe('Polygon');

    const axeResults = await axe.run(container);
    expect(axeResults.violations).toHaveLength(0);
  });

  it('operator rolünde durum güncelleme onay penceresi açılır ve kısa not zorunludur (P9, P10)', async () => {
    const onConfirm = vi.fn().mockResolvedValue(undefined);
    render(
      <IncidentDetailPanel
        detail={sampleDetail}
        role="operator"
        nowEpochSec={1760000000 + 10 * 60}
        onStatusChange={onConfirm}
      />
    );
    fireEvent.click(screen.getByTestId('btn-open-status-modal'));
    expect(screen.getByRole('dialog')).toBeInTheDocument();

    // Boş/kısa notla gönderim engellenmeli (P10)
    fireEvent.change(screen.getByLabelText(/Zorunlu Kısa Not/i), { target: { value: 'ab' } });
    fireEvent.submit(screen.getByRole('dialog').querySelector('form')!);
    expect(await screen.findByRole('alert')).toHaveTextContent('en az 3 karakter');
    expect(onConfirm).not.toHaveBeenCalled();

    // Geçerli notla onay -> onConfirm çağrılır
    fireEvent.change(screen.getByLabelText(/Zorunlu Kısa Not/i), { target: { value: 'Saha ekibi doğruladı' } });
    fireEvent.submit(screen.getByRole('dialog').querySelector('form')!);
    await waitFor(() => expect(onConfirm).toHaveBeenCalledWith('inc-test01', 'aranıyor', 'Saha ekibi doğruladı'));
  });

  it('StatusUpdateModal hata durumunda mesaj gösterir ve Vazgeç ile kapanır', async () => {
    const onClose = vi.fn();
    const onConfirm = vi.fn().mockRejectedValue(new Error('fail'));
    render(
      <StatusUpdateModal
        incidentId="inc-1"
        currentStatus="aranıyor"
        onConfirm={onConfirm}
        onClose={onClose}
      />
    );
    fireEvent.change(screen.getByLabelText(/Zorunlu Kısa Not/i), { target: { value: 'Doğrulama notu' } });
    fireEvent.submit(screen.getByRole('dialog').querySelector('form')!);
    expect(await screen.findByRole('alert')).toHaveTextContent('Durum güncellenemedi');
    fireEvent.click(screen.getByRole('button', { name: 'Vazgeç' }));
    expect(onClose).toHaveBeenCalled();
  });

  it('Faz 4.2 A3/A4: olay güveni türetim kuralı ve doğrulanmamış kısa neden etiketi doğru üretilir', async () => {
    const { formatIncidentTrustRule, deriveUnverifiedCardReason } = await import('../utils/panelLogic');
    expect(formatIncidentTrustRule(3, 2)).toBe("Olay güveni: en güvenilir üyeye göre (3 üyeden 2'i Düşük)");
    expect(formatIncidentTrustRule(1, 0)).toBe('Olay güveni: en güvenilir üyeye göre (1 üye)');
    expect(
      deriveUnverifiedCardReason({
        incident_id: 'inc-u1',
        status: 'aranıyor',
        device_count: 1,
        people_count: 1,
        min_battery_percent: 50,
        oldest_signal_epoch_sec: 1,
        newest_signal_epoch_sec: 1,
        independent_observer_count: 0,
        trust_score: 15,
        trust_level: 'Doğrulanmamış',
        trust_reasons: ['kayıtsız (-20)'],
        inconsistent_sighting: false,
        unregistered_device: true,
        is_auto_triggered: false,
        approx_lat: 38.5,
        approx_lon: 35.5,
        accuracy_radius_meters: 40,
        status_history: []
      })
    ).toBe('Kayıtsız cihaz');
    expect(
      deriveUnverifiedCardReason({
        incident_id: 'inc-u2',
        status: 'aranıyor',
        device_count: 1,
        people_count: 1,
        min_battery_percent: 50,
        oldest_signal_epoch_sec: 1,
        newest_signal_epoch_sec: 1,
        independent_observer_count: 1,
        trust_score: 15,
        trust_level: 'Doğrulanmamış',
        trust_reasons: ['tutarsız sighting (-20)'],
        inconsistent_sighting: true,
        unregistered_device: false,
        is_auto_triggered: false,
        approx_lat: 38.5,
        approx_lon: 35.5,
        accuracy_radius_meters: 40,
        status_history: []
      })
    ).toBe('Tutarsız gözlemci');
  });

  it('Enkaz triyaj etiketleri IncidentDetailPanel özet ve üye tablosunda Türkçe gösterilir', () => {
    render(
      <IncidentDetailPanel
        detail={{
          incident: {
            incident_id: 'inc-triage-1',
            status: 'aranıyor',
            device_count: 1,
            people_count: 2,
            min_battery_percent: 45,
            oldest_signal_epoch_sec: 1700000000,
            newest_signal_epoch_sec: 1700000100,
            independent_observer_count: 1,
            trust_score: 70,
            trust_level: 'Orta',
            trust_reasons: [],
            inconsistent_sighting: false,
            unregistered_device: false,
            is_auto_triggered: false,
            approx_lat: 38.5,
            approx_lon: 35.5,
            accuracy_radius_meters: 25,
            status_history: [],
            triage_tags: ['YARALI', 'ILAC']
          },
          members: [
            {
              device_id_hex: 'aabbccdd11223344',
              message_id_hex: '00112233',
              seq: 1,
              active: true,
              people_count: 2,
              battery_percent: 45,
              reconstructed_epoch_sec: 1700000100,
              trust_score: 70,
              trust_level: 'Orta',
              triage_tags: ['YARALI', 'ILAC']
            }
          ],
          sightings: []
        }}
        role="operator"
        nowEpochSec={1700000200}
        onStatusChange={vi.fn()}
      />
    );
    const triageBox = screen.getByTestId('incident-triage-tags');
    expect(triageBox).toHaveTextContent('Yaralı var');
    expect(triageBox).toHaveTextContent('İlaç gerekli');
    expect(triageBox).not.toHaveTextContent('Çocuk / yaşlı');
    expect(screen.getByText('Yaralı var, İlaç gerekli')).toBeInTheDocument();
  });
});
