import { live } from '../data/api'
import type { AlertAt } from '../data/replay'
import { formatTime } from '../format'
import { severities } from './Status'

const roles = ['', 'Station agent', 'Duty manager', 'Quality assurance']

/** Open alerts, the most severe first, with who has them now. */
export function AlertList({ alerts, isLive, onSelect, onChange }: {
  alerts: AlertAt[]
  isLive: boolean
  onSelect: (shipment: string) => void
  onChange: () => void
}) {
  if (alerts.length === 0) return <p className="muted">No open alerts.</p>
  return (
    <div className="list">
      {alerts.map(({ alert, acknowledged, escalation }) => {
        const { color, Icon } = severities[alert.severity]
        return (
          <div key={alert.id} className="alert" role="button" tabIndex={0} onClick={() => onSelect(alert.shipmentId)}
            onKeyDown={(e) => e.key === 'Enter' && onSelect(alert.shipmentId)}>
            <Icon size={16} color={color} aria-label={alert.severity.toLowerCase()} />
            <div>
              <div><strong>{alert.shipmentId}</strong> {alert.message}</div>
              <div className="meta">
                {alert.severity.charAt(0) + alert.severity.slice(1).toLowerCase()} · {formatTime(alert.openedAt)} ·{' '}
                {acknowledged ? `Acknowledged by ${alert.acknowledgedBy}` : `With ${roles[escalation]}${escalation === 1 && alert.airport ? ` at ${alert.airport}` : ''}`}
              </div>
              {isLive && !acknowledged && (
                <button className="button" style={{ marginTop: 4 }} onClick={(e) => {
                  e.stopPropagation()
                  const by = prompt('Your name, for the audit trail')
                  if (!by) return
                  const note = prompt('A note, if any (what you are doing about it)') ?? ''
                  live.acknowledge(alert.id, by, note).then(onChange, (err: Error) => alert && window.alert(err.message))
                }}>Acknowledge</button>
              )}
            </div>
          </div>
        )
      })}
    </div>
  )
}
