import { describe, expect, it } from 'vitest'
import { formatMinutes, placePhrase } from '../src/format'

describe('placePhrase', () => {
  it('reads as part of a sentence, as the server words it', () => {
    expect(placePhrase('RAMP', 'ORD')).toBe('on the ramp at ORD')
    expect(placePhrase('WAREHOUSE', 'RDU')).toBe('in a warehouse at RDU')
    expect(placePhrase('IN_FLIGHT', 'RDU')).toBe('on the flight from RDU')
    expect(placePhrase('COOL_ROOM')).toBe('in a cool room')
  })
})

describe('formatMinutes', () => {
  it('gives hours and minutes past an hour', () => {
    expect(formatMinutes(45)).toBe('45 min')
    expect(formatMinutes(60)).toBe('1 h')
    expect(formatMinutes(383.4)).toBe('6 h 23 min')
  })
})
