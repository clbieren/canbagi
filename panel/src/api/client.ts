import { PANEL_CONFIG } from '../config';
import type {
  AuditLogItem,
  AuthSession,
  IncidentDetail,
  IncidentStatus,
  IncidentSummary,
  SystemHealth,
  UnverifiedSignalCandidate
} from '../types';

export class ApiError extends Error {
  constructor(
    public readonly status: number,
    public readonly errorCode: string,
    message: string
  ) {
    super(message);
  }
}

let inMemoryCsrfToken = '';

export function setCsrfToken(token: string) {
  // Token ASLA localStorage veya sessionStorage'a yazılmaz; yalnızca bellek içi tutulur.
  inMemoryCsrfToken = token;
}

async function requestJson<T>(path: string, init: RequestInit = {}): Promise<T> {
  const headers = new Headers(init.headers);
  if (init.body && !headers.has('Content-Type')) {
    headers.set('Content-Type', 'application/json');
  }
  const method = (init.method || 'GET').toUpperCase();
  if (method !== 'GET' && method !== 'HEAD' && inMemoryCsrfToken) {
    headers.set('X-CSRF-Token', inMemoryCsrfToken);
  }

  const resp = await fetch(`${PANEL_CONFIG.apiBase}${path}`, {
    ...init,
    credentials: 'include',
    headers
  });

  if (!resp.ok) {
    let code = 'ERR_HTTP';
    let msg = 'İstek başarısız';
    try {
      const err = (await resp.json()) as { error_code?: string; message?: string };
      if (err.error_code) code = err.error_code;
      if (err.message) msg = err.message;
    } catch {
      // ignore non-json error body
    }
    throw new ApiError(resp.status, code, msg);
  }
  return (await resp.json()) as T;
}

export const apiClient = {
  login: async (username: string, password: string, totpCode: string): Promise<AuthSession> => {
    const res = await requestJson<AuthSession>('/v1/auth/login', {
      method: 'POST',
      body: JSON.stringify({ username, password, totp_code: totpCode })
    });
    setCsrfToken(res.csrf_token);
    return res;
  },

  me: async (): Promise<AuthSession> => {
    const res = await requestJson<AuthSession>('/v1/auth/me');
    setCsrfToken(res.csrf_token);
    return res;
  },

  logout: async (): Promise<void> => {
    await requestJson<{ status: string }>('/v1/auth/logout', { method: 'POST' });
    setCsrfToken('');
  },

  listIncidents: async (filters: {
    status?: string;
    trustLevel?: string;
    trigger?: string;
    since?: number;
  }): Promise<{ incidents: IncidentSummary[]; total: number }> => {
    const params = new URLSearchParams();
    if (filters.status) params.set('status', filters.status);
    if (filters.trustLevel) params.set('trust_level', filters.trustLevel);
    if (filters.trigger) params.set('trigger', filters.trigger);
    if (filters.since) params.set('since', String(filters.since));
    const qs = params.toString();
    return requestJson(`/v1/incidents${qs ? `?${qs}` : ''}`);
  },

  getIncident: (id: string): Promise<IncidentDetail> => requestJson(`/v1/incidents/${encodeURIComponent(id)}`),

  updateIncidentStatus: (
    id: string,
    status: IncidentStatus,
    note: string
  ): Promise<IncidentSummary> =>
    requestJson(`/v1/incidents/${encodeURIComponent(id)}/status`, {
      method: 'POST',
      body: JSON.stringify({ status, note })
    }),

  listUnverifiedSignals: (): Promise<{ signals: UnverifiedSignalCandidate[] }> =>
    requestJson('/v1/unverified-signals'),

  listAuditLogs: (limit = 50, offset = 0): Promise<{ items: AuditLogItem[]; total: number }> =>
    requestJson(`/v1/audit?limit=${limit}&offset=${offset}`),

  systemHealth: (): Promise<SystemHealth> => requestJson('/v1/system/health')
};
