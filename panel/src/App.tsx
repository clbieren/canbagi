import { useCallback, useEffect, useRef, useState } from 'react';
import { ApiError, apiClient } from './api/client';
import { IncidentDetailPanel } from './components/IncidentDetailPanel';
import { IncidentMap } from './components/IncidentMap';
import { TrustBadge } from './components/TrustBadge';
import { PANEL_CONFIG } from './config';
import { tr } from './i18n/tr';
import type {
  AuditLogItem,
  AuthSession,
  IncidentDetail,
  IncidentStatus,
  IncidentSummary,
  SystemHealth,
  UnverifiedSignalCandidate
} from './types';
import {
  canViewAuditLog,
  computeSignalAge,
  deriveUnverifiedCardReason,
  formatDevicesAndPeople,
  formatIncidentTrustRule,
  formatTriageTagLabel
} from './utils/panelLogic';

type ActiveTab = 'incidents' | 'unverified' | 'audit' | 'health';
type SseState = 'connected' | 'reconnecting' | 'disconnected';

export function App() {
  const [theme, setTheme] = useState<'light' | 'dark'>('light');
  const [session, setSession] = useState<AuthSession | null>(null);
  const [authChecked, setAuthChecked] = useState(false);

  // Giriş formu
  const [username, setUsername] = useState('');
  const [password, setPassword] = useState('');
  const [totpCode, setTotpCode] = useState('');
  const [loginError, setLoginError] = useState('');

  // Panel verileri (E6: Varsayılan görünüm Açık Olaylar; Kapatılanlar ayrı alt sekmede sayaçla)
  const [activeTab, setActiveTab] = useState<ActiveTab>('incidents');
  const [listScope, setListScope] = useState<'open' | 'closed'>('open');
  const [statusFilter, setStatusFilter] = useState('');
  const [trustFilter, setTrustFilter] = useState('');
  const [triggerFilter, setTriggerFilter] = useState('');
  const [incidents, setIncidents] = useState<IncidentSummary[]>([]);
  const [selectedId, setSelectedId] = useState<string | null>(null);
  const [detail, setDetail] = useState<IncidentDetail | null>(null);
  const [unverified, setUnverified] = useState<UnverifiedSignalCandidate[]>([]);
  const [audits, setAudits] = useState<AuditLogItem[]>([]);
  const [health, setHealth] = useState<SystemHealth | null>(null);
  const [sseState, setSseState] = useState<SseState>('reconnecting');
  const [nowEpochSec, setNowEpochSec] = useState(() => Math.floor(Date.now() / 1000));

  useEffect(() => {
    document.documentElement.setAttribute('data-theme', theme);
  }, [theme]);

  useEffect(() => {
    const id = window.setInterval(() => setNowEpochSec(Math.floor(Date.now() / 1000)), 30_000);
    return () => window.clearInterval(id);
  }, []);

  const handleAuthError = useCallback((err: unknown) => {
    if (err instanceof ApiError && err.status === 401) {
      setSession(null);
      setDetail(null);
    }
  }, []);

  useEffect(() => {
    apiClient
      .me()
      .then((s) => setSession(s))
      .catch(() => setSession(null))
      .finally(() => setAuthChecked(true));
  }, []);

  const refreshIncidents = useCallback(async () => {
    if (!session) return;
    try {
      const res = await apiClient.listIncidents({
        status: statusFilter || undefined,
        trustLevel: trustFilter || undefined,
        trigger: triggerFilter || undefined
      });
      setIncidents(res.incidents);
      if (selectedId) {
        const d = await apiClient.getIncident(selectedId);
        setDetail(d);
      }
    } catch (err) {
      handleAuthError(err);
    }
  }, [session, statusFilter, trustFilter, triggerFilter, selectedId, handleAuthError]);

  useEffect(() => {
    if (!session) return;
    refreshIncidents();
  }, [session, refreshIncidents]);

  useEffect(() => {
    if (!session || !selectedId) {
      setDetail(null);
      return;
    }
    apiClient
      .getIncident(selectedId)
      .then((d) => setDetail(d))
      .catch(handleAuthError);
  }, [session, selectedId, handleAuthError]);

  useEffect(() => {
    if (!session) return;
    if (activeTab === 'unverified') {
      apiClient.listUnverifiedSignals().then((r) => setUnverified(r.signals)).catch(handleAuthError);
    } else if (activeTab === 'audit' && canViewAuditLog(session.role)) {
      apiClient.listAuditLogs(50, 0).then((r) => setAudits(r.items)).catch(handleAuthError);
    } else if (activeTab === 'health') {
      apiClient.systemHealth().then((h) => setHealth(h)).catch(handleAuthError);
    }
  }, [session, activeTab, handleAuthError]);

  const refreshRef = useRef(refreshIncidents);
  useEffect(() => {
    refreshRef.current = refreshIncidents;
  }, [refreshIncidents]);

  // Faz 4 B2: Canlı SSE akışı (/v1/stream) + bağlantı durumu göstergesi (debounce'lu, seçime göre yeniden bağlanmaz)
  useEffect(() => {
    if (!session || typeof EventSource === 'undefined') return;
    let lastEventEpoch = Math.floor(Date.now() / 1000);
    let debounceTimer: number | null = null;
    const es = new EventSource(`${PANEL_CONFIG.apiBase}/v1/stream?since=${lastEventEpoch}`, {
      withCredentials: true
    });
    es.addEventListener('connected', () => setSseState('connected'));
    const onIncidentEvent = () => {
      lastEventEpoch = Math.floor(Date.now() / 1000);
      setSseState('connected');
      if (debounceTimer != null) window.clearTimeout(debounceTimer);
      debounceTimer = window.setTimeout(() => {
        refreshRef.current();
      }, 250);
    };
    es.addEventListener('incident_created', onIncidentEvent);
    es.addEventListener('incident_updated', onIncidentEvent);
    es.addEventListener('incident_closed', onIncidentEvent);
    es.onerror = () => {
      setSseState(es.readyState === EventSource.CLOSED ? 'disconnected' : 'reconnecting');
    };
    return () => {
      if (debounceTimer != null) window.clearTimeout(debounceTimer);
      es.close();
    };
  }, [session]);

  const handleLogin = async (e: React.FormEvent) => {
    e.preventDefault();
    setLoginError('');
    try {
      const s = await apiClient.login(username.trim(), password, totpCode.trim());
      setSession(s);
      setPassword('');
      setTotpCode('');
    } catch {
      setLoginError(tr.loginGenericError);
    }
  };

  const handleLogout = async () => {
    try {
      await apiClient.logout();
    } finally {
      setSession(null);
      setDetail(null);
      setSelectedId(null);
      setActiveTab('incidents');
    }
  };

  const handleStatusChange = async (id: string, status: IncidentStatus, note: string) => {
    await apiClient.updateIncidentStatus(id, status, note);
    await refreshIncidents();
  };

  if (!authChecked) {
    return (
      <main style={{ padding: 24 }}>
        <p>Oturum kontrol ediliyor…</p>
      </main>
    );
  }

  if (!session) {
    return (
      <main className="login-shell">
        <h1 style={{ marginTop: 0 }}>{tr.loginTitle}</h1>
        <p className="banner-warn" style={{ borderRadius: 6 }}>
          {tr.decisionSupportBanner}
        </p>
        <form onSubmit={handleLogin} aria-label="Operatör Giriş Formu">
          <div className="form-field">
            <label htmlFor="login-username">{tr.usernameLabel}</label>
            <input
              id="login-username"
              autoComplete="username"
              required
              value={username}
              onChange={(e) => setUsername(e.target.value)}
            />
          </div>
          <div className="form-field">
            <label htmlFor="login-password">{tr.passwordLabel}</label>
            <input
              id="login-password"
              type="password"
              autoComplete="current-password"
              required
              value={password}
              onChange={(e) => setPassword(e.target.value)}
            />
          </div>
          <div className="form-field">
            <label htmlFor="login-totp">{tr.totpLabel}</label>
            <input
              id="login-totp"
              inputMode="numeric"
              pattern="[0-9]{6}"
              maxLength={6}
              required
              value={totpCode}
              onChange={(e) => setTotpCode(e.target.value)}
            />
          </div>
          {loginError && (
            <p role="alert" data-testid="login-error" style={{ color: 'var(--danger)', fontWeight: 600 }}>
              {loginError}
            </p>
          )}
          <button type="submit" className="btn-primary" style={{ width: '100%' }}>
            {tr.loginButton}
          </button>
        </form>
      </main>
    );
  }

  return (
    <div>
      <header className="topbar">
        <h1 className="topbar-title">{tr.appTitle}</h1>
        <div style={{ display: 'flex', flexWrap: 'wrap', gap: 8, alignItems: 'center' }}>
          <span
            data-testid="sse-status-badge"
            className={`badge ${sseState === 'connected' ? 'trust-high' : sseState === 'reconnecting' ? 'trust-medium' : 'trust-low'}`}
          >
            {sseState === 'connected'
              ? tr.sseConnected
              : sseState === 'reconnecting'
                ? tr.sseReconnecting
                : tr.sseDisconnected}
          </span>
          <span>
            {session.username} ({session.role})
          </span>
          <button
            type="button"
            className="btn-secondary"
            onClick={() => setTheme((t) => (t === 'light' ? 'dark' : 'light'))}
          >
            {theme === 'light' ? tr.themeToggleDark : tr.themeToggleLight}
          </button>
          <button type="button" className="btn-secondary" onClick={handleLogout}>
            {tr.logoutButton}
          </button>
        </div>
      </header>

      <div className="banner-warn" role="note">
        {tr.decisionSupportBanner} · {tr.approxLocationWarning}
      </div>

      {sseState !== 'connected' && (
        <div className="banner-danger" role="alert" data-testid="sse-disconnect-warning">
          {sseState === 'disconnected' ? tr.sseDisconnected : tr.sseReconnecting}
        </div>
      )}

      <nav className="tabs" role="tablist" aria-label="Panel Sekmeleri">
        <button
          type="button"
          role="tab"
          className="tab-btn"
          aria-selected={activeTab === 'incidents'}
          onClick={() => setActiveTab('incidents')}
        >
          {tr.tabIncidents} ({incidents.length})
        </button>
        <button
          type="button"
          role="tab"
          className="tab-btn"
          aria-selected={activeTab === 'unverified'}
          onClick={() => setActiveTab('unverified')}
        >
          {tr.tabUnverified}
        </button>
        {canViewAuditLog(session.role) && (
          <button
            type="button"
            role="tab"
            className="tab-btn"
            aria-selected={activeTab === 'audit'}
            onClick={() => setActiveTab('audit')}
          >
            {tr.tabAudit}
          </button>
        )}
        <button
          type="button"
          role="tab"
          className="tab-btn"
          aria-selected={activeTab === 'health'}
          onClick={() => setActiveTab('health')}
        >
          {tr.tabHealth}
        </button>
      </nav>

      <main>
        {activeTab === 'incidents' && (() => {
          const openIncidents = incidents.filter((i) => i.status === 'aranıyor');
          const closedIncidents = incidents.filter((i) => i.status !== 'aranıyor');
          const visibleIncidents = statusFilter ? incidents : listScope === 'open' ? openIncidents : closedIncidents;
          return (
          <>
            <section className="filters" aria-label="Olay Filtreleri">
              <div role="group" aria-label="Olay Kapsamı" style={{ display: 'flex', gap: 6 }}>
                <button
                  type="button"
                  className="tab-btn"
                  aria-selected={listScope === 'open' && !statusFilter}
                  data-testid="scope-open-btn"
                  onClick={() => {
                    setStatusFilter('');
                    setListScope('open');
                  }}
                >
                  Açık Olaylar ({openIncidents.length})
                </button>
                <button
                  type="button"
                  className="tab-btn"
                  aria-selected={listScope === 'closed' && !statusFilter}
                  data-testid="scope-closed-btn"
                  onClick={() => {
                    setStatusFilter('');
                    setListScope('closed');
                  }}
                >
                  Kapatılanlar ({closedIncidents.length})
                </button>
              </div>
              <label>
                Durum
                <select value={statusFilter} onChange={(e) => setStatusFilter(e.target.value)} aria-label="Durum Filtresi">
                  <option value="">Tümü</option>
                  <option value="aranıyor">aranıyor</option>
                  <option value="boş">boş</option>
                  <option value="kurtarıldı">kurtarıldı</option>
                  <option value="kapatıldı">kapatıldı</option>
                </select>
              </label>
              <label>
                Güven Seviyesi
                <select value={trustFilter} onChange={(e) => setTrustFilter(e.target.value)} aria-label="Güven Seviyesi Filtresi">
                  <option value="">Tümü</option>
                  <option value="Yüksek">Yüksek</option>
                  <option value="Orta">Orta</option>
                  <option value="Düşük">Düşük</option>
                  <option value="Doğrulanmamış">Doğrulanmamış</option>
                </select>
              </label>
              <label>
                Tetikleme Türü
                <select value={triggerFilter} onChange={(e) => setTriggerFilter(e.target.value)} aria-label="Tetikleme Türü Filtresi">
                  <option value="">Tümü</option>
                  <option value="manual">Manuel</option>
                  <option value="auto">Otomatik Tetik</option>
                </select>
              </label>
              <button type="button" className="btn-secondary" onClick={refreshIncidents}>
                Yenile
              </button>
            </section>

            <div className="split-layout">
              <section className="incident-list" aria-label="Olay Listesi">
                {visibleIncidents.length === 0 ? (
                  <p style={{ padding: 12 }}>Seçili filtrelere uyan olay kaydı bulunamadı.</p>
                ) : (
                  visibleIncidents.map((inc) => {
                    const age = computeSignalAge(
                      inc.newest_signal_epoch_sec,
                      nowEpochSec,
                      inc.accuracy_radius_meters,
                      PANEL_CONFIG.staleThresholdMinutes
                    );
                    return (
                      <button
                        key={inc.incident_id}
                        type="button"
                        className={`incident-card ${selectedId === inc.incident_id ? 'selected' : ''}`}
                        style={{ opacity: age.fadeOpacity }}
                        data-testid={`incident-card-${inc.incident_id}`}
                        onClick={() => setSelectedId(inc.incident_id)}
                      >
                        <div style={{ display: 'flex', justifyContent: 'space-between', gap: 6, flexWrap: 'wrap' }}>
                          <strong>{inc.incident_id}</strong>
                          <span>Durum: {inc.status}</span>
                        </div>
                        <div style={{ marginTop: 6, display: 'flex', gap: 6, flexWrap: 'wrap', alignItems: 'center' }}>
                          <TrustBadge level={inc.trust_level} score={inc.trust_score} />
                          {deriveUnverifiedCardReason(inc) && (
                            <span className="badge trust-unverified" data-testid="unverified-reason-tag">
                              {deriveUnverifiedCardReason(inc)}
                            </span>
                          )}
                          {age.isStale && <span className="badge badge-stale">{tr.staleBadge}</span>}
                          {inc.is_auto_triggered && <span className="badge badge-auto">{tr.autoTriggerBadge}</span>}
                          {inc.triage_tags &&
                            inc.triage_tags.map((code) => (
                              <span key={code} className="badge badge-triage">
                                {formatTriageTagLabel(code)}
                              </span>
                            ))}
                        </div>
                        {inc.device_count > 1 && (
                          <div style={{ marginTop: 4, fontSize: 12, color: 'var(--text-muted)' }} data-testid="card-trust-rule">
                            {formatIncidentTrustRule(inc.device_count, inc.low_trust_member_count ?? 0)}
                          </div>
                        )}
                        <div style={{ marginTop: 6, fontSize: 14 }}>
                          {formatDevicesAndPeople(inc.device_count, inc.people_count)}
                        </div>
                        <div style={{ fontSize: 13, color: 'var(--text-muted)' }}>
                          {age.label} · Gözlemci: {inc.independent_observer_count} · Pil:{' '}
                          {inc.min_battery_percent != null ? `%${inc.min_battery_percent}` : 'Bilinmiyor'}
                        </div>
                      </button>
                    );
                  })
                )}
              </section>

              <div className="map-pane">
                <IncidentMap incidents={visibleIncidents} selectedId={selectedId} onSelect={setSelectedId} />
                {detail ? (
                  <IncidentDetailPanel
                    detail={detail}
                    role={session.role}
                    nowEpochSec={nowEpochSec}
                    onStatusChange={handleStatusChange}
                  />
                ) : (
                  <div className="detail-card">
                    <p style={{ margin: 0 }}>Ayrıntı görmek için listeden veya haritadan bir olay seçin.</p>
                  </div>
                )}
              </div>
            </div>
          </>
          );
        })()}

        {activeTab === 'unverified' && (
          <section style={{ padding: 16 }} aria-label="Doğrulanmamış Sinyaller">
            <h2>{tr.tabUnverified}</h2>
            <p className="banner-warn" style={{ borderRadius: 6 }}>
              Bu sinyaller tam paketle eşleşmediği için doğrulanmamıştır; tek başına olay oluşturmaz. {tr.approxLocationWarning}
            </p>
            {unverified.length === 0 ? (
              <p>Şu anda en az 2 bağımsız gözlemci tarafından bildirilen doğrulanmamış sinyal yok.</p>
            ) : (
              <div style={{ display: 'grid', gap: 10 }}>
                {unverified.map((s) => (
                  <article key={s.signal_id} className="detail-card" style={{ borderStyle: 'dashed' }}>
                    <span className="badge trust-unverified">? {s.label}</span>
                    <div style={{ marginTop: 6 }}>
                      <strong>kisa_id:</strong> {s.kisa_id_hex} · <strong>seq:</strong> {s.seq} ·{' '}
                      <strong>Bağımsız gözlemci:</strong> {s.independent_observer_count}
                    </div>
                  </article>
                ))}
              </div>
            )}
          </section>
        )}

        {activeTab === 'audit' && canViewAuditLog(session.role) && (
          <section style={{ padding: 16 }} aria-label="Denetim Kaydı">
            <h2>{tr.tabAudit}</h2>
            <table className="data-table">
              <thead>
                <tr>
                  <th>Zaman</th>
                  <th>Aktör</th>
                  <th>Rol</th>
                  <th>İşlem</th>
                  <th>Hedef</th>
                  <th>Ayrıntı</th>
                </tr>
              </thead>
              <tbody>
                {audits.map((a) => (
                  <tr key={a.id}>
                    <td>{new Date(a.created_at_epoch_sec * 1000).toLocaleString('tr-TR')}</td>
                    <td>{a.actor_id}</td>
                    <td>{a.actor_role}</td>
                    <td>{a.action}</td>
                    <td>{a.target_id}</td>
                    <td>{a.details}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </section>
        )}

        {activeTab === 'health' && (
          <section style={{ padding: 16 }} aria-label="Sistem Sağlığı">
            <h2>{tr.tabHealth}</h2>
            {health ? (
              <div className="detail-card">
                <p>Durum: <strong>{health.status}</strong></p>
                <p>Sunucu Sürümü: <strong>{health.version}</strong></p>
                <p>Aktif SSE İstemcisi: <strong>{health.active_sse_clients}</strong></p>
                <p>
                  Son Yükleme:{' '}
                  <strong>
                    {health.last_upload_epoch_sec
                      ? new Date(health.last_upload_epoch_sec * 1000).toLocaleString('tr-TR')
                      : 'Henüz yok'}
                  </strong>
                </p>
              </div>
            ) : (
              <p>Yükleniyor…</p>
            )}
          </section>
        )}
      </main>
      <footer className="synthetic-footer" data-testid="synthetic-data-footer">
        Veriler SENTETİK TEST verisidir (demo/test ortamı; gerçek afetzede verisi içermez).
      </footer>
    </div>
  );
}
