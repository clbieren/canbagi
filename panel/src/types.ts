export type OperatorRole = 'viewer' | 'operator' | 'admin';
export type IncidentStatus = 'aranıyor' | 'boş' | 'kurtarıldı' | 'kapatıldı';
export type TrustLevelLabel = 'Doğrulanmamış' | 'Düşük' | 'Orta' | 'Yüksek';

export interface AuthSession {
  user_id: string;
  username: string;
  role: OperatorRole;
  csrf_token: string;
  expires_at_epoch_sec: number;
}

export interface IncidentStatusHistoryItem {
  status: IncidentStatus;
  note: string;
  actor_id: string;
  changed_at_epoch_sec: number;
}

export interface IncidentSummary {
  incident_id: string;
  status: IncidentStatus;
  device_count: number;
  people_count: number;
  min_battery_percent: number | null;
  oldest_signal_epoch_sec: number;
  newest_signal_epoch_sec: number;
  independent_observer_count: number;
  trust_score: number;
  trust_level: TrustLevelLabel;
  trust_reasons: string[];
  inconsistent_sighting: boolean;
  unregistered_device: boolean;
  is_auto_triggered: boolean;
  approx_lat: number | null;
  approx_lon: number | null;
  accuracy_radius_meters: number | null;
  status_history: IncidentStatusHistoryItem[];
  low_trust_member_count?: number;
  triage_tags?: string[];
}

export interface IncidentMemberSummary {
  device_id_hex: string;
  message_id_hex: string;
  seq: number;
  active: boolean;
  people_count: number | null;
  battery_percent: number | null;
  reconstructed_epoch_sec: number;
  trust_score: number;
  trust_level: string;
  observer_count?: number;
  trust_reasons?: string[];
  triage_tags?: string[];
}

export interface SightingTimelineItem {
  observer_device_id_prefix: string;
  rssi_avg_dbm: number;
  sample_count: number;
  reconstructed_epoch_sec: number;
  inconsistent: boolean;
  target_device_id_prefix?: string | null;
}

export interface IncidentDetail {
  incident: IncidentSummary;
  members: IncidentMemberSummary[];
  sightings: SightingTimelineItem[];
}

export interface UnverifiedSignalCandidate {
  signal_id: string;
  label: 'Doğrulanmamış Sinyal';
  kisa_id_hex: string;
  seq: number;
  independent_observer_count: number;
  claimed_lat: number | null;
  claimed_lon: number | null;
  first_seen_epoch_sec: number;
  last_seen_epoch_sec: number;
  trust_level: 'Doğrulanmamış';
}

export interface AuditLogItem {
  id: string;
  actor_id: string;
  actor_role: string;
  action: string;
  target_id: string;
  details: string;
  ip_address: string;
  created_at_epoch_sec: number;
}

export interface SystemHealth {
  status: string;
  version: string;
  last_upload_epoch_sec: number | null;
  active_sse_clients: number;
}
