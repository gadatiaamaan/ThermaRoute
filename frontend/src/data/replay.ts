import type { Alert, Recording, RiskLevel, Shipment } from './types'

/** Where a shipment is and how it is doing at one minute of a run, worked out from what was recorded. */
export interface ShipmentAt {
  shipment: Shipment
  /** Not yet handed over to the airline. */
  waiting: boolean
  delivered: boolean
  ruined: boolean
  place: string
  /** The airport it is at, or null in the air. */
  airport: string | null
  /** In the air: the flight, where from and to, and how much of the way it has come. */
  flight: { label: string; from: string; to: string; progress: number } | null
  temperature: number | null
  outside: number | null
  inRange: boolean | null
  level: RiskLevel
  chance: number | null
  minutesOut: number
}

export interface AlertAt {
  alert: Alert
  acknowledged: boolean
  escalation: number
}

export interface Totals {
  onTheWay: number
  delivered: number
  outOfRange: number
  atRisk: number
  ruined: number
  valueAtRisk: number
  valueLost: number
}

/** Minutes since the run started, for a time in the recording. */
export function minuteOf(recording: Recording, iso: string): number {
  return (Date.parse(iso) - Date.parse(recording.run.simStart)) / 60000
}

export function timeAt(recording: Recording, minute: number): Date {
  return new Date(Date.parse(recording.run.simStart) + minute * 60000)
}

/** The last minute anything happened in the run. */
export function lastMinute(recording: Recording): number {
  const events = recording.events
  const fromEvents = events.length ? events[events.length - 1][1] : 0
  const fromRun = minuteOf(recording, recording.run.simNow)
  return Math.max(0, Math.min(fromRun, Math.max(fromEvents, 0) + 30))
}

/** The last item at or before a minute, in a list sorted by minute. */
function lastAtOrBefore<T>(items: T[], minute: number, minuteOfItem: (item: T) => number): T | null {
  let lo = 0
  let hi = items.length - 1
  let found: T | null = null
  while (lo <= hi) {
    const mid = (lo + hi) >> 1
    if (minuteOfItem(items[mid]) <= minute) {
      found = items[mid]
      lo = mid + 1
    } else {
      hi = mid - 1
    }
  }
  return found
}

/** Events grouped by shipment, in order. Built once per recording. */
export class Replay {
  readonly recording: Recording
  private readonly events = new Map<string, Recording['events']>()
  private readonly start: number

  constructor(recording: Recording) {
    this.recording = recording
    this.start = Date.parse(recording.run.simStart)
    for (const shipment of recording.shipments) {
      this.events.set(shipment.id, [])
    }
    for (const event of recording.events) {
      this.events.get(event[0])?.push(event)
    }
  }

  minuteOf(iso: string | null): number {
    return iso == null ? Infinity : (Date.parse(iso) - this.start) / 60000
  }

  eventsOf(id: string) {
    return this.events.get(id) ?? []
  }

  shipmentAt(shipment: Shipment, minute: number): ShipmentAt {
    const events = this.eventsOf(shipment.id).filter((e) => e[1] <= minute)
    const waiting = this.minuteOf(shipment.tenderedAt) > minute
    let delivered = false
    let ruined = false
    let airport: string | null = shipment.origin
    let place = 'WAREHOUSE'
    let flight: ShipmentAt['flight'] = null
    let departed: { at: number; label: string; from: string; to: string; flightId: string } | null = null
    for (const [, at, kind, d] of events) {
      switch (kind) {
        case 'MOVED':
          place = String(d.place)
          airport = (d.airport as string) ?? airport
          departed = null
          break
        case 'DEPARTED':
          place = 'IN_FLIGHT'
          departed = { at, label: String(d.flight), from: String(d.from), to: String(d.to), flightId: String(d.flightId) }
          airport = null
          break
        case 'ARRIVED':
          place = 'AIRCRAFT_GROUND'
          airport = String(d.airport)
          departed = null
          break
        case 'DELIVERED':
          delivered = true
          place = 'DELIVERED'
          airport = String(d.airport)
          break
        case 'STABILITY_USED_UP':
        case 'HARD_LIMIT_CROSSED':
          ruined = true
          break
      }
    }
    if (departed) {
      const arrival = this.eventsOf(shipment.id).find(
        (e) => e[2] === 'ARRIVED' && e[1] >= departed.at && e[3].flightId === departed.flightId,
      )
      const leg = shipment.legs.find((l) => l.flightId === departed.flightId)
      const end = arrival ? arrival[1] : leg ? departed.at + (this.minuteOf(leg.scheduledArrival) - this.minuteOf(leg.scheduledDeparture)) : departed.at + 120
      const progress = Math.max(0, Math.min(1, (minute - departed.at) / Math.max(1, end - departed.at)))
      flight = { label: departed.label, from: departed.from, to: departed.to, progress }
    }
    const reading = lastAtOrBefore(shipment.trace, minute, (p) => p[0])
    const risk = lastAtOrBefore(shipment.risk, minute, (p) => p[0])
    const temperature = reading ? reading[1] : null
    const level: RiskLevel = delivered ? (ruined ? 'RUINED' : 'DELIVERED') : ruined ? 'RUINED' : risk ? risk[2] : 'OK'
    return {
      shipment,
      waiting,
      delivered,
      ruined,
      place: waiting ? 'NOT_YET' : place,
      airport,
      flight,
      temperature,
      outside: reading ? reading[2] : null,
      inRange: temperature == null ? null : temperature >= shipment.low && temperature <= shipment.high,
      level,
      chance: ruined ? 1 : risk ? risk[1] : null,
      minutesOut: minutesOutBy(shipment, minute),
    }
  }

  all(minute: number): ShipmentAt[] {
    return this.recording.shipments.map((s) => this.shipmentAt(s, minute))
  }

  /** Alerts open at a minute, with whether they had been acknowledged and how far up they had gone. */
  alertsAt(minute: number): AlertAt[] {
    const open: AlertAt[] = []
    for (const alert of this.recording.alerts) {
      if (this.minuteOf(alert.openedAt) > minute || this.minuteOf(alert.resolvedAt) <= minute) {
        continue
      }
      let escalation = 1
      for (const [, at, kind, d] of this.eventsOf(alert.shipmentId)) {
        if (at > minute) break
        if (kind === 'ALERT_ESCALATED' && d.alert === alert.id) escalation++
      }
      open.push({ alert, acknowledged: this.minuteOf(alert.acknowledgedAt) <= minute, escalation })
    }
    const rank = { CRITICAL: 0, HIGH: 1, MEDIUM: 2 }
    return open.sort((a, b) => rank[a.alert.severity] - rank[b.alert.severity] || b.alert.openedAt.localeCompare(a.alert.openedAt))
  }
}

/** Minutes spent out of the label range up to a minute, from the readings. */
export function minutesOutBy(shipment: Shipment, minute: number): number {
  let total = 0
  const trace = shipment.trace
  for (let i = 1; i < trace.length && trace[i][0] <= minute; i++) {
    const [at, temperature] = trace[i]
    if (temperature < shipment.low || temperature > shipment.high) {
      total += at - trace[i - 1][0]
    }
  }
  return total
}

export function totals(states: ShipmentAt[]): Totals {
  const t: Totals = { onTheWay: 0, delivered: 0, outOfRange: 0, atRisk: 0, ruined: 0, valueAtRisk: 0, valueLost: 0 }
  for (const s of states) {
    if (s.waiting) continue
    if (s.ruined) {
      t.ruined++
      t.valueLost += s.shipment.valueUsd
    }
    if (s.delivered) {
      t.delivered++
      continue
    }
    t.onTheWay++
    if (s.inRange === false) t.outOfRange++
    if (!s.ruined && (s.level === 'AT_RISK' || s.level === 'CRITICAL')) {
      t.atRisk++
      t.valueAtRisk += s.shipment.valueUsd
    }
  }
  return t
}
