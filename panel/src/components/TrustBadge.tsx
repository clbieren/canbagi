import { tr } from '../i18n/tr';
import type { TrustLevelLabel } from '../types';
import { getTrustVisualMeta } from '../utils/panelLogic';

interface TrustBadgeProps {
  level: TrustLevelLabel;
  score: number;
  reasons?: string[];
  showReasons?: boolean;
}

export function TrustBadge({ level, score, reasons = [], showReasons = false }: TrustBadgeProps) {
  const meta = getTrustVisualMeta(level);
  return (
    <div>
      <span
        className={`badge ${meta.cssClass}`}
        aria-label={meta.ariaLabel}
        data-testid="trust-badge"
      >
        <span aria-hidden="true">{meta.icon}</span>
        <span>
          {meta.level} ({score})
        </span>
      </span>
      {showReasons && reasons.length > 0 && (
        <details style={{ marginTop: 6 }}>
          <summary>{tr.whyTrustLevel}</summary>
          <ul style={{ margin: '4px 0 0 18px', padding: 0 }}>
            {reasons.map((r, i) => (
              <li key={i}>{r}</li>
            ))}
          </ul>
        </details>
      )}
    </div>
  );
}
