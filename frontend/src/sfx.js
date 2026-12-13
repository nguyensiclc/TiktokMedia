import { ref } from 'vue'
import { api } from './api'

/** Sound-effect kinds of the library [{key, label, file}], loaded once and shared by every scene card. */
export const sfxKinds = ref([])
/** Topic groups [{key, label}] in display order. */
export const sfxGroups = ref([])
let loading = null

export function loadSfxKinds(force = false) {
  if (!loading || force) {
    loading = Promise.all([api.sfxList(), sfxGroups.value.length ? sfxGroups.value : api.sfxGroups()])
      .then(([l, g]) => { sfxKinds.value = l; sfxGroups.value = g })
      .catch(() => { loading = null })
  }
  return loading
}

/** Kinds split by topic: [{key, label, kinds}] in display order, empty groups left out. */
export function byGroup(groups, kinds) {
  const out = groups.map((g) => ({ ...g, kinds: kinds.filter((k) => k.group === g.key) }))
  const other = kinds.filter((k) => !groups.some((g) => g.key === k.group))
  if (other.length) out.push({ key: 'other', label: 'Khác', kinds: other })
  return out.filter((g) => g.kinds.length)
}

/** Most effects one scene plays at once (same as the backend). */
export const SFX_PER_SCENE = 2
