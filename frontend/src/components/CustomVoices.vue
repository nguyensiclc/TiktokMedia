<script setup>
import { ref, computed, onMounted } from 'vue'
import { api } from '../api'
import { ask } from '../confirm'
import JobLog from './JobLog.vue'

/** Settings → Âm thanh: voices cloned from a recording (Telegram) or a YouTube link; clone a new one from a link. */
const emit = defineEmits(['changed'])
const voices = ref([])
const error = ref('')
const form = ref({ url: '', name: '', start: '', seconds: 8, description: '', consent: false })
const job = ref(null)
const busy = ref(false)
const playing = ref('')
let audio = null

const canClone = computed(() => form.value.url.trim() && form.value.name.trim() && form.value.consent && !busy.value)

async function load() {
  try {
    voices.value = (await api.customVoices()).sort((a, b) => String(b.createdAt).localeCompare(String(a.createdAt)))
  } catch (e) {
    error.value = e.message
  }
}

async function clone() {
  error.value = ''
  const f = form.value
  if (voices.value.some((v) => v.name.toLowerCase() === f.name.trim().toLowerCase())
      && !(await ask({ title: `Ghi đè giọng "${f.name.trim()}"?`, message: 'Đã có giọng cùng tên. Giọng cũ sẽ được thay bằng giọng clone mới.', confirmLabel: 'Ghi đè' }))) return
  busy.value = true
  try {
    const j = await api.cloneVoiceYoutube({
      url: f.url.trim(), name: f.name.trim(), start: String(f.start).trim(), seconds: f.seconds,
      description: f.description.trim(), consent: f.consent
    })
    job.value = j.id
  } catch (e) {
    error.value = e.message
    busy.value = false
  }
}

async function cloned() {
  busy.value = false
  await load()
  emit('changed')
}

function play(v, kind = 'preview') {
  const key = v.name + kind
  if (audio) { audio.pause(); audio = null }
  if (playing.value === key) { playing.value = ''; return }
  audio = new Audio(`/api/voices/custom/${encodeURIComponent(v.name)}/audio?kind=${kind}&t=${encodeURIComponent(v.createdAt)}`)
  playing.value = key
  audio.onended = audio.onerror = () => { playing.value = '' }
  audio.play().catch(() => { playing.value = '' })
}

async function remove(v) {
  if (!(await ask({ title: `Xoá giọng "${v.name}"?`, message: 'File mẫu và bản đọc thử sẽ bị xoá. Dự án đang chọn giọng này cần chọn giọng khác trước khi đọc lại.', confirmLabel: 'Xoá', danger: true, icon: 'alert' }))) return
  try {
    await api.deleteCustomVoice(v.name)
    await load()
    emit('changed')
  } catch (e) {
    error.value = e.message
  }
}

function source(v) {
  if (v.sourceUrl) return v.sourceTitle || 'YouTube'
  return v.source ? 'File gửi qua Telegram' : ''
}

function at(sec) {
  const s = Math.round(sec || 0)
  return `${Math.floor(s / 60)}:${String(s % 60).padStart(2, '0')}`
}

onMounted(load)
defineExpose({ load })
</script>

<template>
  <div class="panel">
    <h3><Icon name="mic" />Giọng clone</h3>
    <p class="hint" style="margin-top:0">
      Giọng clone dùng được như giọng có sẵn: chọn ở "Giọng đọc mặc định" bên trên hoặc ở bước "Giọng &amp; nhạc" của từng dự án.
    </p>
    <div v-if="error" class="error-bar">{{ error }}</div>

    <div v-if="voices.length" class="list">
      <div v-for="v in voices" :key="v.name" class="row item">
        <div class="grow">
          <strong>{{ v.name }}</strong>
          <span v-if="v.description" class="muted small"> · {{ v.description }}</span>
          <div class="muted small">
            <template v-if="v.sourceUrl">
              <a :href="v.sourceUrl" target="_blank" rel="noopener">{{ source(v) }}</a> · từ {{ at(v.start) }}
            </template>
            <template v-else>{{ source(v) }}</template>
            · mẫu {{ Number(v.seconds || 0).toFixed(1) }} giây
          </div>
        </div>
        <button v-if="v.preview" class="small" @click="play(v)">
          <Icon :name="playing === v.name + 'preview' ? 'stop' : 'play'" /> Đọc thử
        </button>
        <button class="small" title="Nghe đoạn giọng gốc đã dùng để clone" @click="play(v, 'clip')">
          <Icon :name="playing === v.name + 'clip' ? 'stop' : 'play'" /> Mẫu gốc
        </button>
        <button class="small danger" :aria-label="`Xoá giọng ${v.name}`" @click="remove(v)"><Icon name="trash" /></button>
      </div>
    </div>
    <p v-else class="muted small">Chưa có giọng clone nào.</p>

    <h4>Clone giọng từ YouTube</h4>
    <div class="grid2">
      <div class="field" style="grid-column: 1 / -1">
        <label for="yt-url">Link video YouTube</label>
        <input id="yt-url" v-model="form.url" placeholder="https://www.youtube.com/watch?v=… hoặc https://youtu.be/…" spellcheck="false" />
      </div>
      <div class="field"><label for="yt-name">Tên giọng</label><input id="yt-name" v-model="form.name" placeholder="VD: Giọng kể chuyện" maxlength="64" /></div>
      <div class="field"><label for="yt-desc">Mô tả (không bắt buộc)</label><input id="yt-desc" v-model="form.description" placeholder="VD: nam trầm, kể chuyện" maxlength="64" /></div>
      <div class="field">
        <label for="yt-start">Giây bắt đầu có giọng nói (trống = tự tìm)</label>
        <input id="yt-start" v-model="form.start" placeholder="VD: 1:15 hoặc 75" />
      </div>
      <div class="field">
        <label for="yt-sec">Độ dài mẫu: <strong>{{ form.seconds }} giây</strong></label>
        <input id="yt-sec" v-model.number="form.seconds" type="range" min="3" max="12" step="1" />
      </div>
    </div>
    <p class="hint">
      Chọn đoạn chỉ có <strong>một người nói</strong>, rõ, ít nhạc nền (VieNeu cần 3–8 giây, tối đa 12). App chỉ tải khoảng 45 giây
      quanh giây bắt đầu, không tải cả video. Lần đầu sẽ cài công cụ yt-dlp (khoảng 1 phút).
    </p>
    <label class="row chk"><input v-model="form.consent" type="checkbox" />
      <span>Đây là giọng của tôi, hoặc chủ giọng đã đồng ý cho tôi clone và dùng giọng này</span></label>
    <div class="row">
      <button class="primary" :disabled="!canClone" @click="clone">
        <Icon :name="busy ? 'loader' : 'mic'" /> {{ busy ? 'Đang clone…' : 'Clone giọng' }}
      </button>
      <span v-if="!form.consent && form.url" class="muted small">Cần đánh dấu xác nhận ở trên.</span>
    </div>
    <div v-if="job" style="margin-top:10px"><JobLog :job-id="job" @done="cloned" /></div>
  </div>
</template>

<style scoped>
h4 { margin: 16px 0 8px; font-size: 14px; }
.list { display: flex; flex-direction: column; gap: 6px; margin-bottom: 6px; }
.item { background: var(--panel-2); border-radius: 8px; padding: 8px 10px; gap: 8px; }
.small { font-size: 12px; }
.chk { gap: 8px; color: var(--text); font-size: 14px; margin: 6px 0 10px; align-items: flex-start; flex-wrap: nowrap; }
.chk span { flex: 1; }
.chk input { width: auto; margin-top: 3px; }
</style>
