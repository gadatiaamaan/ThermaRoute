/** The shapes the server's export and API use. */

export type RiskLevel = 'OK' | 'WATCH' | 'AT_RISK' | 'CRITICAL' | 'RUINED' | 'DELIVERED'

export interface Run {
  id: number
  scenario: string
  policy: 'WATCH' | 'ACT'
  speed: number
  seed: number
  shipments: number
  simStart: string
  simEnd: string
  simNow: string
  status: 'RUNNING' | 'PAUSED' | 'FINISHED' | 'STOPPED'
}

export interface Leg {
  position: number
  flightId: string
  carrier: string
  number: string
  origin: string
  destination: string
  scheduledDeparture: string
  scheduledArrival: string
  departedAt: string | null
  arrivedAt: string | null
  status: 'PLANNED' | 'DEPARTED' | 'ARRIVED' | 'CANCELLED' | 'MISSED' | 'REPLACED'
  addedBy: 'PLAN' | 'AIRLINE' | 'THERMAROUTE'
}

export interface Alert {
  id: number
  shipmentId: string
  runId: number
  kind: string
  severity: 'CRITICAL' | 'HIGH' | 'MEDIUM'
  status: 'OPEN' | 'ACKNOWLEDGED' | 'RESOLVED'
  message: string
  airport: string | null
  openedAt: string
  escalation: number
  respondBy: string
  acknowledgedBy: string | null
  acknowledgedNote: string | null
  acknowledgedAt: string | null
  resolvedAt: string | null
}

/** [minutes since the run started, inside °C, outside °C, place index] */
export type TracePoint = [number, number, number, number]
/** [minutes since the run started, chance of ruin, level] */
export type RiskPoint = [number, number, RiskLevel]
/** [shipment id, minutes since the run started, kind, details] */
export type EventRow = [string, number, string, Record<string, unknown>]

export interface Shipment {
  id: string
  runId: number
  number: number
  product: string
  productName: string
  range: string
  low: number
  high: number
  budgetMinutes: number
  container: string
  containerName: string
  shipper: string
  consignee: string
  origin: string
  destination: string
  valueUsd: number
  tracker: 'LIVE' | 'BUFFERS_IN_FLIGHT'
  tenderedAt: string
  dueAt: string
  status: string
  place: string
  airport: string | null
  riskLevel: RiskLevel
  riskChance: number | null
  ruined: boolean
  ruinedReason: string | null
  minutesOut: number
  excursions: number
  deliveredAt: string | null
  legs: Leg[]
  alerts: Alert[]
  actions: { id: number; kind: string; body: Record<string, unknown>; askedAt: string; appliedAt: string | null; result: string | null }[]
  trace: TracePoint[]
  risk: RiskPoint[]
}

export interface Recording {
  format: number
  run: Run
  places: string[]
  shipments: Shipment[]
  events: EventRow[]
  alerts: Alert[]
}

export interface Airport {
  code: string
  name: string
  city: string
  latitude: number
  longitude: number
  timeZone: string
  coolRoom: boolean
}

export interface Scenario {
  id: string
  name: string
  summary: string
  flightsThatDay: number
  cancelledShare: number
  hourLateShare: number
}

export interface RunSummary {
  id: number
  scenario: string
  policy: 'WATCH' | 'ACT'
  shipments: number
  delivered: number
  ruined: number
  valueLostUsd: number
  withExcursion: number
  minutesOut: number
  deliveredLate: number
  fixesApplied: number
  alerts: number
}

export interface DemoEntry {
  scenario: Scenario
  watch: RunSummary
  act: RunSummary
  files: { watch: string; act: string }
}

export interface Cell {
  airport: string
  month: number
  hour: number
  chanceExcursion: number
  minutesOutMedian: number
  chanceLateHour: number
  airMean: number
}

export interface Option {
  id: string
  kind: 'KEEP' | 'HOLD' | 'REBOOK'
  title: string
  explanation: string
  flights: { flight: string; from: string; to: string; scheduledDeparture: string; scheduledArrival: string }[]
  holds: string[]
  forecast: {
    chanceRuined: number
    chanceExcursion: number
    minutesOutMedian: number
    arrivalMedian: string | null
    arrivalLate: string | null
    level: RiskLevel
  }
  recommended: boolean
}
