<script setup>
import { computed } from 'vue'
import { fileUrl, isVideo } from '../api'
import { sfxKinds, sfxGroups, byGroup, loadSfxKinds, SFX_PER_SCENE } from '../sfx'
import { silent, leadOf, holdOf, MAX_PAUSE } from '../timing'

const props = defineProps({
  scene: Object,
  index: Number,
  total: Number,
  projectId: String,
  version: String,
  busy: Boolean,
  isRef: Boolean,
  scriptMode: Boolean
})
const emit = defineEmits(['change', 'remove', 'move', 'flow', 'canva', 'voice', 'upload', 'clear', 'ref'])
const audioUrl = computed(() => props.scene.audioFile && fileUrl(props.projectId, 'assets', props.scene.audioFile, props.version))

const mediaUrl = computed(() => props.scene.mediaFile && fileUrl(props.projectId, 'assets', props.scene.mediaFile, props.version))
/** Modern history: the real photo found on the web for this scene, attached as a reference when generating. */
const refPhotoUrl = computed(() => props.scene.refPhoto && fileUrl(props.projectId, 'assets', props.scene.refPhoto, props.version))
function dropRefPhoto() {
  emit('clear', 'refPhoto')
}

function pick(kind, accept) {
  const input = document.createElement('input')
  input.type = 'file'
  input.accept = accept
  input.onchange = () => input.files[0] && emit('upload', kind, input.files[0])
  input.click()
}

const words = computed(() => (props.scene.narration || '').trim().split(/\s+/).filter(Boolean).length)
const shown = computed(() => (words.value ? Math.max(2, words.value / 3) : props.scene.duration || 4))
const pauses = computed(() => leadOf(props.scene) + holdOf(props.scene))
// Lead / hold: 0 clears it (sent as 0 so the server knows to clear it).
function setPause(field, v) {
  const n = Number(v)
  props.scene[field] = Number.isFinite(n) && n > 0.05 ? Math.round(Math.min(MAX_PAUSE, n) * 10) / 10 : 0
  emit('change')
}
const isLast = computed(() => props.index === props.total - 1)

const sourceLabel = { flow: 'Google Flow', canva: 'Canva', upload: 'Tải lên' }

// Sound effects of this scene (keys of the library), at most 2.
loadSfxKinds()
// Each is a short cue {key, at, length}: it plays `length` seconds from the words `at` of the narration.
// Old projects may still hold plain keys.
const sfx = computed(() => (props.scene.sfx || []).map((c) => (typeof c === 'string' ? { key: c, at: null, length: null } : c)))
const kindOf = (key) => sfxKinds.value.find((k) => k.key === key)
const addable = computed(() => sfxKinds.value.filter((k) => !sfx.value.some((c) => c.key === k.key)))
function addSfx(e) {
  const key = e.target.value
  e.target.value = ''
  if (!key || sfx.value.length >= SFX_PER_SCENE) return
  props.scene.sfx = [...sfx.value, { key, at: null, length: 3 }]
  emit('change')
}
function setCue(key, field, value) {
  props.scene.sfx = sfx.value.map((c) => (c.key === key ? { ...c, [field]: value } : c))
  emit('change')
}
// Loudness of this scene's effects: soft / normal (null) / loud.
function setSfxLevel(e) {
  props.scene.sfxLevel = e.target.value || null
  emit('change')
}
function removeSfx(key) {
  props.scene.sfx = sfx.value.filter((c) => c.key !== key)
  emit('change')
}
</script>

<template>
  <div class="panel scene" :class="{ busy }">
    <div class="media">
      <video v-if="mediaUrl && isVideo(scene.mediaFile)" :src="mediaUrl" controls muted />
      <img v-else-if="mediaUrl" :src="mediaUrl" />
      <div v-else class="placeholder muted">Chưa có hình</div>
      <span v-if="scene.mediaSource" class="badge src">{{ sourceLabel[scene.mediaSource] || scene.mediaSource }}</span>
      <span v-if="isRef" class="badge ref" title="Các cảnh Canva khác dùng ảnh này để giữ nhân vật và phong cách"><Icon name="star" :size="13" /> Tham chiếu</span>
    </div>

    <div class="body">
      <div class="row head">
        <strong>Cảnh {{ index + 1 }}</strong>
        <span v-if="busy" class="badge">⏳ đang xử lý</span>
        <span class="grow" />
        <button class="small" :disabled="index === 0" @click="emit('move', -1)">↑</button>
        <button class="small" :disabled="index === total - 1" @click="emit('move', 1)">↓</button>
        <button class="small danger icon-only" title="Xoá cảnh" aria-label="Xoá cảnh" @click="emit('remove')"><Icon name="x" /></button>
      </div>

      <div class="field">
        <label>{{ scriptMode ? 'Lời script (hiện trên hình cho người đọc)' : 'Lời đọc (giọng đọc)' }}</label>
        <textarea v-model="scene.narration" rows="2" @input="emit('change')" />
      </div>
      <div class="field">
        <label>Prompt hình ảnh (Flow / Canva)</label>
        <textarea v-model="scene.imagePrompt" rows="2" @input="emit('change')" />
      </div>
      <div v-if="refPhotoUrl" class="row photo-ref">
        <a :href="refPhotoUrl" target="_blank" rel="noopener"><img :src="refPhotoUrl" alt="Ảnh thật tham chiếu" /></a>
        <span class="muted grow">Ảnh thật tham chiếu (gửi kèm khi tạo ảnh Flow)
          <a v-if="scene.refPhotoSource" :href="scene.refPhotoSource" target="_blank" rel="noopener noreferrer">· nguồn</a>
        </span>
        <button class="small" title="Không dùng ảnh thật này làm tham chiếu" @click="dropRefPhoto">Bỏ ảnh thật</button>
      </div>

      <div class="row actions">
        <button class="small" :disabled="busy" title="Tạo lại ảnh cảnh này bằng Google Flow" @click="emit('flow', 'image')"><Icon name="flow" /> Flow ảnh</button>
        <button class="small" :disabled="busy" @click="emit('flow', 'video')"><Icon name="film" /> Flow video</button>
        <button class="small" :disabled="busy" @click="emit('canva')"><Icon name="palette" /> Canva</button>
        <button class="small" @click="pick('media', 'image/*,video/*')">⬆ Hình/clip</button>
        <button v-if="scene.mediaFile" class="small" @click="emit('clear', 'media')">Bỏ hình</button>
        <button v-if="scene.canvaMediaId && !isRef" class="small" @click="emit('ref')"><Icon name="star" /> Làm tham chiếu</button>
      </div>

      <div class="row actions sfx">
        <span class="muted">Tiếng hiệu ứng:</span>
        <span v-for="c in sfx" :key="c.key" class="badge chip" :class="{ missing: sfxKinds.length && !kindOf(c.key)?.file }"
              :title="sfxKinds.length && !kindOf(c.key)?.file ? 'Thư viện chưa có file cho tiếng này (Cài đặt → Tiếng hiệu ứng)' : ''">
          {{ kindOf(c.key)?.label || c.key }}
          <span class="cue-label">từ</span>
          <input class="cue-at" :value="c.at || ''" placeholder="đầu cảnh" :aria-label="'Bắt đầu ở chữ (chép từ lời đọc) cho ' + (kindOf(c.key)?.label || c.key)"
                 title="Vài chữ chép đúng từ lời đọc: tiếng bắt đầu khi giọng đọc tới đó"
                 @change="setCue(c.key, 'at', $event.target.value.trim() || null)" />
          <input class="cue-len" type="number" min="1" max="8" step="0.5" :value="c.length ?? ''" placeholder="auto"
                 :aria-label="'Số giây cho ' + (kindOf(c.key)?.label || c.key)" title="Số giây tiếng vang (1–8)"
                 @change="setCue(c.key, 'length', $event.target.value === '' ? null : Number($event.target.value))" />
          <span class="cue-label">s</span>
          <button class="x" :aria-label="'Bỏ ' + (kindOf(c.key)?.label || c.key)" @click="removeSfx(c.key)">×</button>
        </span>
        <span v-if="!sfx.length" class="muted">không có</span>
        <select v-if="sfx.length < SFX_PER_SCENE && addable.length" class="add" aria-label="Thêm tiếng hiệu ứng" @change="addSfx">
          <option value="">+ Thêm tiếng…</option>
          <optgroup v-for="g in byGroup(sfxGroups, addable)" :key="g.key" :label="g.label">
            <option v-for="k in g.kinds" :key="k.key" :value="k.key">{{ k.label }}{{ k.file ? '' : ' (chưa có file)' }}</option>
          </optgroup>
        </select>
        <select v-if="sfx.length" class="add" aria-label="Độ to tiếng hiệu ứng của cảnh" title="Độ to tiếng hiệu ứng của cảnh này"
                :value="scene.sfxLevel || ''" @change="setSfxLevel">
          <option value="soft">Nhỏ</option>
          <option value="">Vừa</option>
          <option value="loud">To</option>
        </select>
      </div>

      <div v-if="silent(scene)" class="row actions pace">
        <span class="muted">🎬 Cảnh không lời: chỉ hình + tiếng hiệu ứng, dài</span>
        <input v-model.number="scene.duration" type="number" min="1" step="0.5" class="dur" @input="emit('change')" />
        <span class="muted">s</span>
      </div>
      <div v-else class="row actions pace">
        <span class="muted">Nhịp: chờ trước lời</span>
        <input type="number" min="0" :max="MAX_PAUSE" step="0.1" class="dur" :value="leadOf(scene) || ''" placeholder="0"
               title="Số giây chỉ có hình và tiếng hiệu ứng trước khi chữ hiện / giọng vào" @change="setPause('lead', $event.target.value)" />
        <span class="muted">s · giữ hình sau lời</span>
        <input type="number" min="0" :max="MAX_PAUSE" step="0.1" class="dur" :value="holdOf(scene) || ''" placeholder="0"
               title="Số giây giữ hình sau khi hết lời" @change="setPause('hold', $event.target.value)" />
        <span class="muted">s</span>
      </div>

      <div v-if="scriptMode && !silent(scene)" class="row actions">
        <span class="muted">⏱ {{ words }} từ → {{ (shown + pauses).toFixed(1) }}s (3 từ mỗi giây, tối thiểu 2s{{ pauses ? ', cộng ' + pauses.toFixed(1) + 's chờ' : '' }})</span>
        <span v-if="!isLast && words" class="muted">· chữ kết thúc bằng "..."</span>
      </div>
      <div v-else-if="!scriptMode && !silent(scene)" class="row actions">
        <button class="small" :disabled="busy || !scene.narration" @click="emit('voice')"><Icon name="mic" /> {{ scene.audioFile ? 'Tạo lại giọng' : 'Tạo giọng' }}</button>
        <button class="small" @click="pick('audio', 'audio/*')">⬆ Audio</button>
        <audio v-if="audioUrl" :src="audioUrl" controls class="grow" />
        <span v-if="scene.audioDuration" class="muted">{{ scene.audioDuration.toFixed(1) }}s</span>
        <button v-if="scene.audioFile" class="small" @click="emit('clear', 'audio')">Bỏ audio</button>
        <template v-if="!scene.audioFile">
          <span class="muted">Thời lượng</span>
          <input v-model.number="scene.duration" type="number" min="1" step="0.5" class="dur" @input="emit('change')" />
          <span class="muted">s</span>
        </template>
      </div>
    </div>
  </div>
</template>

<style scoped>
.scene { display: flex; gap: 16px; }
.scene.busy { border-color: var(--warn); }
.media {
  width: 240px; flex-shrink: 0; aspect-ratio: 16/9; background: var(--bg); border-radius: 8px;
  overflow: hidden; position: relative; display: flex; align-items: center; justify-content: center;
}
.media img, .media video { width: 100%; height: 100%; object-fit: contain; }
.placeholder { font-size: 12px; }
.src { position: absolute; left: 6px; top: 6px; }
.ref { position: absolute; right: 6px; top: 6px; background: var(--warn); color: #1a1300; border-color: var(--warn); }
.scene:has(.ref) { border-color: var(--warn); }
.body { flex: 1; min-width: 0; }
.head { margin-bottom: 8px; }
.actions { margin-top: 6px; }
audio { height: 30px; min-width: 160px; }
.dur { width: 70px; }
.pace { gap: 6px; align-items: center; flex-wrap: wrap; font-size: 12px; }
.sfx { gap: 6px; align-items: center; font-size: 12px; flex-wrap: wrap; }
.chip { display: inline-flex; align-items: center; gap: 4px; }
.chip.missing { border-color: var(--warn); color: var(--warn); }
.chip .x { border: 0; background: none; padding: 0 2px; cursor: pointer; color: inherit; font-size: 14px; line-height: 1; }
.sfx .add { width: auto; font-size: 12px; padding: 2px 6px; }
.chip .cue-label { opacity: 0.7; }
.chip input { font-size: 12px; padding: 1px 4px; height: auto; }
.chip .cue-at { width: 120px; }
.chip .cue-len { width: 48px; }
.photo-ref { gap: 8px; align-items: center; margin-top: 4px; font-size: 12px; }
.photo-ref img { width: 64px; height: 40px; object-fit: cover; border-radius: 4px; display: block; }
@media (max-width: 820px) {
  .scene { flex-direction: column; gap: 10px; }
  .media { width: 100%; aspect-ratio: auto; height: 46vh; max-height: 420px; }
  audio { min-width: 0; width: 100%; }
}
</style>
