// Scene timing, the same rules as the server (Project.sceneDuration / Project.wordsWindow).

export const MAX_PAUSE = 5

export const words = (s) => (s.narration || '').trim().split(/\s+/).filter(Boolean).length

/** A scene with no words: only its picture and sound effects. */
export const silent = (s) => !(s.narration || '').trim()

const pause = (v) => {
  const n = Number(v)
  return Number.isFinite(n) && n > 0.05 ? Math.round(Math.min(MAX_PAUSE, n) * 10) / 10 : 0
}
export const leadOf = (s) => (silent(s) ? 0 : pause(s.lead))
export const holdOf = (s) => (silent(s) ? 0 : pause(s.hold))

/** Seconds a scene lasts; ignoreCustom gives the automatic length. */
export function sceneDuration(project, s, ignoreCustom = false) {
  const fixed = s.duration > 0 ? s.duration : 4
  const custom = !ignoreCustom && s.customDuration > 0.2
  if (silent(s)) return custom ? s.customDuration : fixed
  const pauses = leadOf(s) + holdOf(s)
  const voice = !project.scriptMode && s.audioFile && s.audioDuration
  const w = words(s)
  const spoken = voice ? s.audioDuration + 0.3 : project.scriptMode ? Math.max(2, w / 3) : fixed
  if (custom) {
    if (voice) return Math.max(s.customDuration, pauses + spoken)
    return pauses > 0 ? Math.max(s.customDuration, pauses + 0.5) : s.customDuration
  }
  return pauses + spoken
}

/** [start, end] seconds inside a scene of dur seconds while its words show / the voice speaks. */
export function wordsWindow(s, dur) {
  const start = Math.min(leadOf(s), Math.max(0, dur - 0.5))
  const end = Math.max(start + 0.5, dur - holdOf(s))
  return [start, Math.min(dur, end)]
}
