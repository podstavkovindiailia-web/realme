import { describe, expect, it } from 'vitest'
import { formatSize, formatDuration } from './format.js'

describe('formatSize', () => {
  it('переводит байты в КБ/МБ/ГБ', () => {
    expect(formatSize(512)).toBe('512 Б')
    expect(formatSize(2048)).toBe('2 КБ')
    expect(formatSize(5 * 1024 * 1024)).toBe('5 МБ')
  })
})

describe('formatDuration', () => {
  it('переводит миллисекунды в секунды и минуты', () => {
    expect(formatDuration(3000)).toBe('3 с')
    expect(formatDuration(120000)).toBe('2 мин')
  })
})
