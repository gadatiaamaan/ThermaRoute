import { describe, expect, it } from 'vitest'
import { clockTicks } from '../src/charts/scale'

describe('clockTicks', () => {
  // Minute 0 is 08:54 UTC, as on a run that starts then.
  const origin = Date.parse('2024-07-19T08:54:00Z')
  const clock = (m: number) => new Date(origin + m * 60000).toISOString().slice(11, 16)

  it('ticks on round hours, not on minutes counted from the start', () => {
    const ticks = clockTicks([0, 900], 5, origin)
    expect(ticks.map(clock)).toEqual(['09:00', '12:00', '15:00', '18:00', '21:00'])
  })

  it('uses shorter steps for a shorter stretch', () => {
    expect(clockTicks([0, 120], 4, origin).map(clock)).toEqual(['09:00', '09:30', '10:00', '10:30'])
  })

  it('crosses midnight', () => {
    expect(clockTicks([600, 1800], 3, origin).map(clock)).toEqual(['00:00', '08:00'])
  })
})
