import { useState } from 'react';
import { PANEL_CONFIG } from '../config';
import { tr } from '../i18n/tr';
import type { IncidentDetail, IncidentStatus, OperatorRole } from '../types';
import {
  buildIncidentGeoJson,
  canMutateIncidentStatus,
  computeSignalAge,
  formatDevicesAndPeople,
  formatIncidentTrustRule,
  formatTriageTagLabel
} from '../utils/panelLogic';
import { StatusUpdateModal } from './StatusUpdateModal';
import { TrustBadge } from './TrustBadge';

interface IncidentDetailPanelProps {
  detail: IncidentDetail;
  role: OperatorRole;
  nowEpochSec: number;
  onStatusChange: (incidentId: string, status: IncidentStatus, note: string) => Promise<void>;
}

export function IncidentDetailPanel({
  detail,
  role,
  nowEpochSec,
  onStatusChange
}: IncidentDetailPanelProps) {
  const [showModal, setShowModal] = useState(false);
  const inc = detail.incident;
  const age = computeSignalAge(
    inc.newest_signal_epoch_sec,
    nowEpochSec,
    inc.accuracy_radius_meters,
    PANEL_CONFIG.staleThresholdMinutes
  );

  const handleExportGeoJson = () => {
    const content = buildIncidentGeoJson(detail);
    const blob = new Blob([content], { type: 'application/geo+json' });
    const url = URL.createObjectURL(blob);
    const a = document.createElement('a');
    a.href = url;
    a.download = `${inc.incident_id}.geojson`;
    a.click();
    URL.revokeObjectURL(url);
  };

  return (
    <section className="detail-card" aria-label="Olay Ayrıntısı" data-testid="incident-detail">
      <div style={{ display: 'flex', flexWrap: 'wrap', justifyContent: 'space-between', gap: 8 }}>
        <div>
          <h2 style={{ margin: '0 0 4px 0' }}>Olay: {inc.incident_id}</h2>
          <p style={{ margin: 0, fontWeight: 600 }}>
            Durum: <span>{inc.status}</span> · {age.label}{' '}
            {age.isStale && <span className="badge badge-stale">{tr.staleBadge}</span>}
            {inc.is_auto_triggered && (
              <span className="badge badge-auto" style={{ marginLeft: 6 }}>
                {tr.autoTriggerBadge}
              </span>
            )}
          </p>
          {inc.triage_tags && inc.triage_tags.length > 0 && (
            <div style={{ display: 'flex', gap: 6, flexWrap: 'wrap', marginTop: 6 }} data-testid="incident-triage-tags">
              {inc.triage_tags.map((code) => (
                <span key={code} className="badge badge-triage">
                  {formatTriageTagLabel(code)}
                </span>
              ))}
            </div>
          )}
        </div>
        <div style={{ display: 'flex', gap: 8, alignItems: 'center' }}>
          <button type="button" className="btn-secondary" onClick={handleExportGeoJson}>
            {tr.exportGeoJson}
          </button>
          {canMutateIncidentStatus(role) ? (
            <button
              type="button"
              className="btn-primary"
              data-testid="btn-open-status-modal"
              onClick={() => setShowModal(true)}
            >
              Durum Güncelle
            </button>
          ) : (
            <span style={{ fontSize: 13, color: 'var(--text-muted)' }} data-testid="viewer-readonly-notice">
              {tr.viewerReadOnlyNotice}
            </span>
          )}
        </div>
      </div>

      <p className="banner-warn" style={{ marginTop: 10, borderRadius: 6 }}>
        {tr.approxLocationWarning}
      </p>

      <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(220px, 1fr))', gap: 10, marginTop: 10 }}>
        <div>
          <strong>Sayılar:</strong>
          <div>{formatDevicesAndPeople(inc.device_count, inc.people_count)}</div>
          <small style={{ color: 'var(--text-muted)' }}>{tr.peopleDuplicateWarning}</small>
        </div>
        <div>
          <strong>En Düşük Pil / Gözlemci:</strong>
          <div>
            Pil: {inc.min_battery_percent != null ? `%${inc.min_battery_percent}` : 'Bilinmiyor'} · Bağımsız gözlemci:{' '}
            {inc.independent_observer_count}
          </div>
        </div>
        <div>
          <TrustBadge level={inc.trust_level} score={inc.trust_score} reasons={inc.trust_reasons} showReasons />
          <div style={{ fontSize: 12, color: 'var(--text-muted)', marginTop: 4 }} data-testid="incident-trust-rule">
            {formatIncidentTrustRule(inc.device_count, inc.low_trust_member_count ?? 0)}
          </div>
        </div>
      </div>

      <h3>Üyeler (Cihaz Bazında)</h3>
      <table className="data-table">
        <thead>
          <tr>
            <th>Cihaz ID</th>
            <th>Seq</th>
            <th>Aktif</th>
            <th>Kişi</th>
            <th>Pil</th>
            <th>Triyaj</th>
            <th>Gözlemci</th>
            <th>Güven & Kırılım</th>
          </tr>
        </thead>
        <tbody>
          {detail.members.map((m) => (
            <tr key={`${m.device_id_hex}-${m.seq}`}>
              <td>{m.device_id_hex}</td>
              <td>{m.seq}</td>
              <td>{m.active ? 'Evet' : 'Kapalı (Tombstone)'}</td>
              <td>{m.people_count ?? 'Bilinmiyor'}</td>
              <td>{m.battery_percent != null ? `%${m.battery_percent}` : 'Bilinmiyor'}</td>
              <td>
                {m.triage_tags && m.triage_tags.length > 0
                  ? m.triage_tags.map(formatTriageTagLabel).join(', ')
                  : '—'}
              </td>
              <td>{m.observer_count ?? 0}</td>
              <td>
                <strong>{m.trust_level} ({m.trust_score})</strong>
                {m.trust_reasons && m.trust_reasons.length > 0 && (
                  <div style={{ fontSize: 12, color: 'var(--text-muted)' }}>{m.trust_reasons.join(' · ')}</div>
                )}
              </td>
            </tr>
          ))}
        </tbody>
      </table>

      <h3>Gözlem (Sighting) Zaman Çizelgesi</h3>
      {detail.sightings.length === 0 ? (
        <p style={{ color: 'var(--text-muted)' }}>Henüz gözlem kaydı yok.</p>
      ) : (
        <ul>
          {detail.sightings.map((s, idx) => {
            const minsAgo = Math.max(0, Math.floor((nowEpochSec - s.reconstructed_epoch_sec) / 60));
            return (
              <li key={idx}>
                Gözlemci {s.observer_device_id_prefix}…
                {s.target_device_id_prefix ? ` → Hedef cihaz ${s.target_device_id_prefix}…` : ''} · ort. RSSI {s.rssi_avg_dbm} dBm ({s.sample_count} örnek) · {minsAgo} dk önce (
                {new Date(s.reconstructed_epoch_sec * 1000).toLocaleString('tr-TR')})
                {s.inconsistent ? ' · [TUTARSIZ KONUM]' : ''}
              </li>
            );
          })}
        </ul>
      )}

      <h3>Durum Geçmişi</h3>
      {inc.status_history.length === 0 ? (
        <p style={{ color: 'var(--text-muted)' }}>Henüz durum değişikliği kaydedilmedi.</p>
      ) : (
        <ol data-testid="status-history-list">
          {inc.status_history.map((h, i) => (
            <li key={i}>
              <strong>{h.status}</strong> — {h.note} ({h.actor_id},{' '}
              {new Date(h.changed_at_epoch_sec * 1000).toLocaleString('tr-TR')})
            </li>
          ))}
        </ol>
      )}

      {showModal && (
        <StatusUpdateModal
          incidentId={inc.incident_id}
          currentStatus={inc.status}
          onConfirm={(s, n) => onStatusChange(inc.incident_id, s, n)}
          onClose={() => setShowModal(false)}
        />
      )}
    </section>
  );
}
