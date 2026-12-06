import { ref } from 'vue'
import { api } from './api'

/** Sound-effect kinds of the library [{key, label, file}], loaded once and shared by every scene card. */
export const sfxKinds = ref([])
let loading = null

export function loadSfxKinds(force = false) {
  if (!loading || force) {
    loading = api.sfxList().then((l) => { sfxKinds.value = l }).catch(() => { loading = null })
  }
  return loading
}

/** Most effects one scene plays at once (same as the backend). */
export const SFX_PER_SCENE = 2
