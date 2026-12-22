import type { Airport, Alert, Cell, DemoEntry, Option, Recording, Run, RunSummary, Scenario } from './types'

async function get<T>(path: string): Promise<T> {
  const response = await fetch(path)
  if (!response.ok) throw new Error(await message(response))
  return response.json() as Promise<T>
}

async function send<T>(method: string, path: string, body?: unknown): Promise<T> {
  const headers: Record<string, string> = { 'Content-Type': 'application/json' }
  const key = sessionStorage.getItem('thermaroute-key')
  if (key) headers['X-Api-Key'] = key
  const response = await fetch(path, { method, headers, body: body === undefined ? undefined : JSON.stringify(body) })
  if (!response.ok) throw new Error(await message(response))
  return response.json() as Promise<T>
}

async function message(response: Response): Promise<string> {
  try {
    const body = await response.json()
    return body.error ?? response.statusText
  } catch {
    return response.statusText || `The server answered ${response.status}`
  }
}

/** Recordings bundled with the site, which play without a server. */
export const demo = {
  index: () => get<DemoEntry[]>('/demo/index.json'),
  recording: (file: string) => get<Recording>(`/demo/${file}`),
  airports: () => get<Airport[]>('/demo/airports.json'),
  trends: () => get<TrendFile>('/demo/trends.json'),
  model: () => get<ModelInfo>('/demo/model.json'),
}

export interface TrendFile {
  airports: string[]
  hours: number[]
  /** "PRODUCT|CONTAINER|HOUR" → rows of [chance of an excursion, median minutes out], by airport then month */
  cells: Record<string, [number, number][]>
  /** hour → rows of [chance of leaving an hour late, mean air temperature], by airport then month */
  context: Record<string, [number, number][]>
}

export interface ModelInfo {
  flightsMeasured: number
  evaluation: Record<string, unknown>
}

/** One product, container and hour of departure risk from the server, in the same shape as the recorded file. */
async function liveTrends(product: string, container: string, hour: number): Promise<TrendFile> {
  const rows = await get<Cell[]>(`/api/trends/departures?product=${product}&container=${container}&hour=${hour}`)
  rows.sort((a, b) => a.airport.localeCompare(b.airport) || a.month - b.month)
  return {
    airports: [...new Set(rows.map((r) => r.airport))],
    hours: [6, 10, 15, 20],
    cells: { [`${product}|${container}|${hour}`]: rows.map((r) => [r.chanceExcursion, r.minutesOutMedian]) },
    context: { [String(hour)]: rows.map((r) => [r.chanceLateHour, r.airMean]) },
  }
}

/** The running server. */
export const live = {
  model: () => get<ModelInfo>('/api/model'),
  trends: liveTrends,
  status: () => get<{ leader: boolean; monitoring: string }>('/api/status'),
  airports: () => get<Airport[]>('/api/airports'),
  scenarios: () => get<Scenario[]>('/api/scenarios'),
  current: () => get<Run>('/api/runs/current'),
  export: (id: number) => get<Recording>(`/api/runs/${id}/export`),
  start: (body: { scenario: string; policy: string; speed?: number; shipments?: number }) => send<Run>('POST', '/api/runs', body),
  pause: (id: number) => send<Run>('POST', `/api/runs/${id}/pause`),
  resume: (id: number) => send<Run>('POST', `/api/runs/${id}/resume`),
  stop: (id: number) => send<Run>('POST', `/api/runs/${id}/stop`),
  options: (shipment: string) => get<Option[]>(`/api/shipments/${shipment}/options`),
  apply: (shipment: string, option: string, by: string) =>
    send<{ command: number; option: string }>('POST', `/api/shipments/${shipment}/options/${encodeURIComponent(option)}/apply`, { by }),
  acknowledge: (alert: number, by: string, note: string) => send<Alert>('POST', `/api/alerts/${alert}/acknowledge`, { by, note }),
  writeReport: (shipment: string) => send<Report>('POST', `/api/shipments/${shipment}/report`),
  verify: (shipment: string) => get<Verification>(`/api/shipments/${shipment}/audit/verify`),
  runs: () => get<RunSummary[]>('/api/trends/runs'),
  departures: (product: string, container: string, hour: number) =>
    get<Cell[]>(`/api/trends/departures?product=${product}&container=${container}&hour=${hour}`),
}

export interface Report {
  shipmentId: string
  writtenAt: string
  writer: string
  body: string
  checks: Record<string, { passed: boolean; problems: string[] }>
}

export interface Verification {
  shipmentId: string
  intact: boolean
  entries: number
  brokenAt: number | null
  problem: string | null
  headHash: string | null
}
