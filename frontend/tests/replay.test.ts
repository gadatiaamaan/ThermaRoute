import { describe, expect, it } from 'vitest'
import { Replay, minutesOutBy, totals } from '../src/data/replay'
import type { Recording, Shipment } from '../src/data/types'

const start = '2024-07-19T10:00:00Z'
const at = (minute: number) => new Date(Date.parse(start) + minute * 60000).toISOString()

function shipment(id: string, overrides: Partial<Shipment> = {}): Shipment {
  return {
    id, runId: 1, number: 1, product: 'INSULIN', productName: 'Insulin pens', range: '2 to 8 °C', low: 2, high: 8,
    budgetMinutes: 1440, container: 'BOX_48', containerName: 'Passive box, 48 hours', shipper: 'A', consignee: 'B',
    origin: 'PHX', destination: 'ORD', valueUsd: 100000, tracker: 'LIVE', tenderedAt: at(10), dueAt: at(600),
    status: 'DELIVERED', place: 'DELIVERED', airport: 'ORD', riskLevel: 'DELIVERED', riskChance: 0, ruined: false,
    ruinedReason: null, minutesOut: 0, excursions: 0, deliveredAt: at(400), alerts: [], actions: [],
    legs: [{ position: 1, flightId: 'AA-1-PHX', carrier: 'AA', number: '1', origin: 'PHX', destination: 'ORD',
      scheduledDeparture: at(100), scheduledArrival: at(300), departedAt: at(110), arrivedAt: at(290),
      status: 'ARRIVED', addedBy: 'PLAN' }],
    trace: [[10, 5, 30, 0], [60, 6, 35, 2], [100, 9, 40, 3], [110, 10, 38, 4], [200, 7, 14, 4], [300, 6, 25, 3]],
    risk: [[15, 0.02, 'OK'], [60, 0.3, 'AT_RISK'], [200, 0.1, 'WATCH']],
    ...overrides,
  }
}

function recording(): Recording {
  return {
    format: 1,
    run: { id: 1, scenario: '2024-07-19', policy: 'WATCH', speed: 300, seed: 1, shipments: 2, simStart: start,
      simEnd: at(2000), simNow: at(2000), status: 'FINISHED' },
    places: ['COOL_ROOM', 'WAREHOUSE', 'RAMP', 'AIRCRAFT_GROUND', 'IN_FLIGHT', 'DELIVERED'],
    shipments: [shipment('R1-001'), shipment('R1-002', { tenderedAt: at(500), valueUsd: 50000 })],
    events: [
      ['R1-001', 10, 'BOOKED', {}],
      ['R1-001', 60, 'MOVED', { place: 'RAMP', airport: 'PHX' }],
      ['R1-001', 110, 'DEPARTED', { flight: 'AA 1', flightId: 'AA-1-PHX', from: 'PHX', to: 'ORD' }],
      ['R1-001', 290, 'ARRIVED', { flight: 'AA 1', flightId: 'AA-1-PHX', airport: 'ORD' }],
      ['R1-001', 400, 'DELIVERED', { airport: 'ORD' }],
    ],
    alerts: [{ id: 7, shipmentId: 'R1-001', runId: 1, kind: 'RISK', severity: 'HIGH', status: 'RESOLVED',
      message: '30% chance', airport: 'PHX', openedAt: at(60), escalation: 1, respondBy: at(75),
      acknowledgedBy: 'J', acknowledgedNote: null, acknowledgedAt: at(70), resolvedAt: at(200) }],
  }
}

describe('Replay', () => {
  const replay = new Replay(recording())

  it('places a shipment at its airport before it flies', () => {
    const s = replay.shipmentAt(recording().shipments[0], 80)
    expect(s.place).toBe('RAMP')
    expect(s.airport).toBe('PHX')
    expect(s.flight).toBeNull()
    expect(s.level).toBe('AT_RISK')
  })

  it('moves a shipment along its flight in proportion to the time flown', () => {
    const s = replay.shipmentAt(recording().shipments[0], 200)
    expect(s.airport).toBeNull()
    expect(s.flight?.from).toBe('PHX')
    expect(s.flight?.progress).toBeCloseTo(90 / 180, 5)
  })

  it('knows a shipment not yet handed over, and one delivered', () => {
    const [first, second] = replay.all(450)
    expect(second.waiting).toBe(true)
    expect(first.delivered).toBe(true)
    expect(first.level).toBe('DELIVERED')
  })

  it('shows an alert only while it was open, and whether it had been acknowledged', () => {
    expect(replay.alertsAt(50)).toHaveLength(0)
    expect(replay.alertsAt(65)[0].acknowledged).toBe(false)
    expect(replay.alertsAt(70)[0].acknowledged).toBe(true)
    expect(replay.alertsAt(200)).toHaveLength(0)
  })

  it('adds up time out of range from the readings', () => {
    const s = recording().shipments[0]
    expect(minutesOutBy(s, 99)).toBe(0)
    expect(minutesOutBy(s, 110)).toBe(50)
  })

  it('counts value at risk only for shipments still on the way', () => {
    const t = totals(replay.all(80))
    expect(t.onTheWay).toBe(1)
    expect(t.atRisk).toBe(1)
    expect(t.valueAtRisk).toBe(100000)
    expect(totals(replay.all(450)).valueAtRisk).toBe(0)
  })
})
