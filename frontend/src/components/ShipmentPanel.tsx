import { X } from 'lucide-react'
import { useEffect, useState } from 'react'
import { live, type Report, type Verification } from '../data/api'
import type { Replay } from '../data/replay'
import type { Option, Shipment } from '../data/types'
import { formatClock, formatMinutes, formatMoney, formatPercent, formatPlace, formatTemperature, formatTime, sentence } from '../format'
import { TimeChart } from '../charts/TimeChart'
import { Status } from './Status'

interface Props {
  replay: Replay
  shipment: Shipment
  minute: number
  isLive: boolean
  onClose: () => void
}

/** Everything about one shipment: its temperatures, its risk, its flights, and its audit trail. */
export function ShipmentPanel({ replay, shipment, minute, isLive, onClose }: Props) {
  const state = replay.shipmentAt(shipment, minute)
  const timeOf = (m: number) => replay.recording.run.simStart && new Date(Date.parse(replay.recording.run.simStart) + m * 60000)
  const start = replay.minuteOf(shipment.tenderedAt) - 30
  const finish = Math.max(replay.minuteOf(shipment.deliveredAt ?? shipment.dueAt) + 30, Math.min(minute, start + 60))
  const domain: [number, number] = [start, Math.max(finish, start + 120)]
  const events = replay.eventsOf(shipment.id).filter((e) => e[1] <= minute)
  const origin = Date.parse(replay.recording.run.simStart)
  // When and why it was ruined, once it has been.
  const ruin = events.find((e) => e[2] === 'HARD_LIMIT_CROSSED' || e[2] === 'STABILITY_USED_UP')
  const ruinReason = ruin && (ruin[2] === 'HARD_LIMIT_CROSSED'
    ? `Reached ${Number(ruin[3].temperature).toFixed(1)} °C, ${Number(ruin[3].temperature) < Number(ruin[3].limit) ? 'below' : 'above'} its ${ruin[3].limit} °C limit, at ${formatClock(timeOf(ruin[1]))}`
    : `Used all its allowed time out of range at ${formatClock(timeOf(ruin[1]))}`)
  const markers = ruin ? [{ minute: ruin[1], label: 'Ruined' }] : []

  useEffect(() => {
    const close = (e: KeyboardEvent) => e.key === 'Escape' && onClose()
    window.addEventListener('keydown', close)
    return () => window.removeEventListener('keydown', close)
  }, [onClose])

  return (
    <>
      <div className="drawer-backdrop" onClick={onClose} />
      <aside className="drawer" aria-label={`Shipment ${shipment.id}`}>
        <div className="drawer-head">
          <div>
            <h2>{shipment.id} · {shipment.productName}</h2>
            <div className="muted">{shipment.shipper} at {shipment.origin} → {shipment.consignee} at {shipment.destination}</div>
          </div>
          <div className="spacer" />
          <button className="button" onClick={onClose} aria-label="Close"><X size={16} /></button>
        </div>

        <div className="card facts">
          <div><span>Status</span><Status level={state.level} chance={state.chance} />{ruinReason && <div className="muted small">{ruinReason}</div>}</div>
          <div><span>Where</span>{state.flight ? `On ${state.flight.label}, ${state.flight.from} → ${state.flight.to}` : `${formatPlace(state.place)}${state.airport ? `, ${state.airport}` : ''}`}</div>
          <div><span>Inside now</span>{formatTemperature(state.temperature)} <span className="muted">range {shipment.range}</span></div>
          <div><span>Time out of range</span>{formatMinutes(state.minutesOut)} <span className="muted">of {formatMinutes(shipment.budgetMinutes)}</span></div>
          <div><span>Container</span>{shipment.containerName}</div>
          <div><span>Tracker</span>{shipment.tracker === 'LIVE' ? 'Sends live' : 'Quiet in flight, sends on landing'}</div>
          <div><span>Value</span>{formatMoney(shipment.valueUsd)}</div>
          <div><span>Due</span>{formatTime(shipment.dueAt)}</div>
        </div>

        <div className="card">
          <div className="card-head"><h3>Temperature</h3><span className="muted small">Inside the container and outside it, from the tracker</span></div>
          <TimeChart
            ariaLabel={`Temperatures of ${shipment.id}`}
            domain={domain}
            now={minute}
            origin={origin}
            markers={markers}
            minuteLabel={(m) => formatTime(timeOf(m))}
            axisLabel={(m) => formatClock(timeOf(m))}
            yTick={(v) => `${v}°`}
            references={[{ value: shipment.high, label: `High ${shipment.high} °C` }, { value: shipment.low, label: `Low ${shipment.low} °C` }]}
            series={[
              { name: 'Inside', color: 'var(--series-1)', points: shipment.trace.map((p) => [p[0], p[1]]), format: (v) => `${v.toFixed(1)} °C` },
              { name: 'Outside', color: 'var(--series-2)', points: shipment.trace.map((p) => [p[0], p[2]]), format: (v) => `${v.toFixed(1)} °C` },
            ]}
          />
        </div>

        {shipment.risk.length > 0 && (
          <div className="card">
            <div className="card-head"><h3>Chance of ruin</h3><span className="muted small">Forecast every 15 minutes from hundreds of possible trips</span></div>
            <TimeChart
              ariaLabel={`Forecast chance of ruin for ${shipment.id}`}
              domain={domain}
              now={minute}
              origin={origin}
              markers={markers}
              height={150}
              yDomain={[0, 1]}
              minuteLabel={(m) => formatTime(timeOf(m))}
              axisLabel={(m) => formatClock(timeOf(m))}
              yTick={(v) => `${Math.round(v * 100)}%`}
              references={[{ value: 0.5, label: 'Critical 50%' }, { value: 0.2, label: 'At risk 20%' }]}
              series={[{ name: 'Chance of ruin', color: 'var(--series-1)', step: true, until: ruin?.[1], points: shipment.risk.map((p) => [p[0], p[1]]), format: formatPercent }]}
            />
          </div>
        )}

        <div className="card">
          <div className="card-head"><h3>Flights</h3></div>
          <table>
            <thead><tr><th>Flight</th><th>From</th><th>To</th><th>Scheduled</th><th>Left</th><th>Status</th><th>Booked by</th></tr></thead>
            <tbody>
              {shipment.legs.filter((l) => replay.minuteOf(l.scheduledDeparture) - 24 * 60 <= minute).map((l) => (
                <tr key={l.position} style={{ cursor: 'default' }}>
                  <td>{l.carrier} {l.number}</td><td>{l.origin}</td><td>{l.destination}</td>
                  <td className="num">{formatTime(l.scheduledDeparture)}</td>
                  <td className="num">{replay.minuteOf(l.departedAt) <= minute ? formatClock(l.departedAt!) : '–'}</td>
                  <td>{legStatus(l.status, replay.minuteOf(l.departedAt) <= minute, replay.minuteOf(l.arrivedAt) <= minute)}</td>
                  <td>{l.addedBy === 'PLAN' ? 'Original plan' : l.addedBy === 'AIRLINE' ? 'Airline' : 'ThermaRoute'}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>

        {isLive && !state.delivered && !state.ruined && <Options shipment={shipment} />}
        {isLive && <Record shipment={shipment} />}

        <div className="card">
          <div className="card-head"><h3>Audit trail</h3><span className="muted small">{events.length} entries so far, each chained to the one before by its hash</span></div>
          <ul className="timeline">
            {events.slice().reverse().map(([, at, kind, details], i) => (
              <li key={i}><span className="muted num small">{formatTime(timeOf(at))}</span><span>{describe(kind, details)}</span></li>
            ))}
          </ul>
        </div>
      </aside>
    </>
  )
}

function legStatus(status: string, departed: boolean, arrived: boolean) {
  if (status === 'CANCELLED') return 'Cancelled'
  if (status === 'MISSED') return 'Connection missed'
  if (status === 'REPLACED') return 'Replaced'
  if (arrived) return 'Arrived'
  if (departed) return 'In the air'
  return 'Planned'
}

/** One line for an audit entry. */
export function describe(kind: string, d: Record<string, unknown>): string {
  const s = (k: string) => String(d[k] ?? '')
  switch (kind) {
    case 'BOOKED': return `Booked on ${(d.flights as string[] | undefined)?.join(', ') ?? 'its flights'}`
    case 'MOVED': return `${formatPlace(s('place'))} at ${s('airport')}`
    case 'DEPARTED': return `Left on ${s('flight')} to ${s('to')}${Number(d.minutesLate) > 0 ? `, ${d.minutesLate} min late` : ''}`
    case 'ARRIVED': return `Landed at ${s('airport')} on ${s('flight')}`
    case 'FLIGHT_CANCELLED': return `${s('flight')} was cancelled`
    case 'CONNECTION_MISSED': return `Missed the connection to ${s('flight')} at ${s('airport')}`
    case 'REBOOKED': return d.stranded ? `No flight could be found from ${s('airport')}` :
      `Rebooked by ${s('by') === 'THERMAROUTE' ? 'ThermaRoute' : 'the airline'} onto ${(d.flights as { flight: string }[]).map((f) => f.flight).join(', ')}`
    case 'DELIVERED': return `Delivered at ${s('airport')}`
    case 'EXCURSION_STARTED': return `Left its range at ${Number(d.temperature).toFixed(1)} °C, ${formatPlace(s('place')).toLowerCase()}${d.airport ? ` at ${s('airport')}` : ''}`
    case 'EXCURSION_ENDED': return `Back in range after ${d.minutes} min, peak ${Number(d.peak).toFixed(1)} °C`
    case 'STABILITY_HALF_USED': return `Half of its allowed time out of range used`
    case 'STABILITY_USED_UP': return `All of its allowed time out of range used: ruined`
    case 'HARD_LIMIT_CROSSED': return `Reached ${Number(d.temperature).toFixed(1)} °C, ${Number(d.temperature) < Number(d.limit) ? 'below' : 'above'} its ${d.limit} °C limit: ruined`
    case 'READINGS_MISSING': return `${d.count} readings never arrived`
    case 'MONITORING_ENDED': return `Monitoring ended: ${d.readings} readings, ${d.minutesOut} min out of range`
    case 'RISK_CHANGED': return `Risk now ${sentence(s('level')).replace('_', ' ')}, ${formatPercent(Number(d.chanceRuined))} chance of ruin${d.cause ? `, mostly ${s('cause')}` : ''}`
    case 'OPTION_APPLIED': return `${s('option')}, chosen by ${s('by') === 'THERMAROUTE' ? "ThermaRoute's duty rules" : s('by')}`
    case 'ALERT_OPENED': return `Alert: ${s('message')}`
    case 'ALERT_ESCALATED': return `Alert passed to ${s('to')}: not acknowledged in time`
    case 'ALERT_ACKNOWLEDGED': return `Alert acknowledged by ${s('by')}${d.note ? `: "${s('note')}"` : ''}`
    case 'ALERT_RESOLVED': return `Alert closed: ${s('why')}`
    case 'REPORT_WRITTEN': return `Deviation report written`
    default: return sentence(kind)
  }
}

function Options({ shipment }: { shipment: Shipment }) {
  const [options, setOptions] = useState<Option[] | null>(null)
  const [error, setError] = useState<string | null>(null)
  const [done, setDone] = useState<string | null>(null)
  const load = () => live.options(shipment.id).then(setOptions, (e: Error) => setError(e.message))
  return (
    <div className="card">
      <div className="card-head">
        <h3>What could be done</h3>
        <span className="muted small">Each choice is forecast the same way, on the same possible trips</span>
        <div className="spacer" />
        <button className="button" onClick={load}>{options ? 'Forecast again' : 'Forecast the options'}</button>
      </div>
      {error && <div className="notice">{error}</div>}
      {done && <div className="notice">{done}</div>}
      <div className="stack">
        {options?.map((o) => (
          <div key={o.id} className={`option${o.recommended ? ' recommended' : ''}`}>
            <div>
              <strong>{o.title}</strong> {o.recommended && <span className="badge accent">Recommended</span>}
              <div className="muted small">{o.explanation}</div>
            </div>
            <div style={{ textAlign: 'right' }}>
              <div><strong className="num">{formatPercent(o.forecast.chanceRuined)}</strong> <span className="muted small">chance of ruin</span></div>
              <div className="muted small">arrives about {formatTime(o.forecast.arrivalMedian)}</div>
              {o.kind !== 'KEEP' && (
                <button className="button" style={{ marginTop: 6 }} onClick={() => {
                  const by = prompt('Your name, for the audit trail')
                  if (by) live.apply(shipment.id, o.id, by).then((r) => { setDone(`${r.option}: sent to the handlers.`); setOptions(null) }, (e: Error) => setError(e.message))
                }}>Choose this</button>
              )}
            </div>
          </div>
        ))}
      </div>
    </div>
  )
}

function Record({ shipment }: { shipment: Shipment }) {
  const [report, setReport] = useState<Report | null>(null)
  const [check, setCheck] = useState<Verification | null>(null)
  const [busy, setBusy] = useState(false)
  return (
    <div className="card">
      <div className="card-head">
        <h3>Record</h3>
        <div className="spacer" />
        <button className="button" onClick={() => live.verify(shipment.id).then(setCheck)}>Check the audit trail</button>
        <button className="button" disabled={busy} onClick={() => { setBusy(true); live.writeReport(shipment.id).then(setReport).finally(() => setBusy(false)) }}>
          {busy ? 'Writing…' : 'Write the deviation report'}
        </button>
      </div>
      {check && (
        <div className="notice small">
          {check.intact ? `All ${check.entries} entries check out. Latest hash ${check.headHash?.slice(0, 16)}…` : `The trail does not check out: ${check.problem}`}
        </div>
      )}
      {report && (
        <>
          <div className="muted small" style={{ margin: '8px 0' }}>
            Written by {report.writer.startsWith('gemini') ? 'Gemini, and every number, time, flight and airport in it checked against the facts' : 'the template, from the facts alone'}
          </div>
          <div className="report">{report.body}</div>
        </>
      )}
    </div>
  )
}
