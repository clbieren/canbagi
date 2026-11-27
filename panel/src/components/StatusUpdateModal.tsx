import { useState } from 'react';
import { tr } from '../i18n/tr';
import type { IncidentStatus } from '../types';

interface StatusUpdateModalProps {
  incidentId: string;
  currentStatus: IncidentStatus;
  onConfirm: (status: IncidentStatus, note: string) => Promise<void>;
  onClose: () => void;
}

const STATUSES: IncidentStatus[] = ['aranıyor', 'boş', 'kurtarıldı', 'kapatıldı'];

export function StatusUpdateModal({
  incidentId,
  currentStatus,
  onConfirm,
  onClose
}: StatusUpdateModalProps) {
  const [status, setStatus] = useState<IncidentStatus>(currentStatus);
  const [note, setNote] = useState('');
  const [error, setError] = useState('');
  const [submitting, setSubmitting] = useState(false);

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    if (note.trim().length < 3) {
      setError('Lütfen en az 3 karakterlik kısa bir gerekçe notu girin.');
      return;
    }
    setSubmitting(true);
    setError('');
    try {
      await onConfirm(status, note.trim());
      onClose();
    } catch {
      setError('Durum güncellenemedi.');
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <div className="modal-backdrop" role="dialog" aria-modal="true" aria-labelledby="status-modal-title">
      <div className="modal-box">
        <h2 id="status-modal-title" style={{ marginTop: 0 }}>
          {tr.statusUpdateTitle}: {incidentId}
        </h2>
        <p className="banner-warn" style={{ borderRadius: 6 }}>
          {tr.statusConfirmWarning}
        </p>
        <form onSubmit={handleSubmit}>
          <div className="form-field">
            <label htmlFor="new-status-select">Yeni Durum</label>
            <select
              id="new-status-select"
              value={status}
              onChange={(e) => setStatus(e.target.value as IncidentStatus)}
            >
              {STATUSES.map((s) => (
                <option key={s} value={s}>
                  {s}
                </option>
              ))}
            </select>
          </div>
          <div className="form-field">
            <label htmlFor="status-note-input">{tr.statusNoteLabel}</label>
            <textarea
              id="status-note-input"
              rows={3}
              required
              minLength={3}
              maxLength={256}
              value={note}
              onChange={(e) => setNote(e.target.value)}
            />
          </div>
          {error && (
            <p role="alert" style={{ color: 'var(--danger)', fontWeight: 600 }}>
              {error}
            </p>
          )}
          <div style={{ display: 'flex', gap: 8, justifyContent: 'flex-end' }}>
            <button type="button" className="btn-secondary" onClick={onClose}>
              Vazgeç
            </button>
            <button type="submit" className="btn-primary" disabled={submitting}>
              {submitting ? 'Kaydediliyor…' : 'Onayla ve Kaydet'}
            </button>
          </div>
        </form>
      </div>
    </div>
  );
}
