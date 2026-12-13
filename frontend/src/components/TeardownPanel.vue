<script setup>
import { ref, computed, onMounted } from 'vue'
import { api } from '../api'
import { ask } from '../confirm'
import Icon from './Icon.vue'

/**
 * Structure video ("how it works inside"): pick an object of the 3D library, let Claude write the script (each scene
 * gets a 3D shot, the original patent drawing or a Flow picture), then render the 3D shots with Blender.
 */
const props = defineProps({ project: Object, busy: Boolean })
const emit = defineEmits(['run', 'error'])

const templates = ref([])
const picked = ref(props.project.teardown || null)
const scenes = ref(props.project.kind === 'youtube-short' ? 8 : 10)
const english = computed(() => props.project.language === 'en')

onMounted(async () => {
  try {
    templates.value = await api.teardownTemplates()
    if (!picked.value && templates.value.length === 1) picked.value = templates.value[0].id
  } catch (e) {
    emit('error', e.message)
  }
})

const current = computed(() => templates.value.find((t) => t.id === picked.value))
const fromTemplate = computed(() => (props.project.scenes || []).filter((s) => s.teardownShot))
const shotScenes = computed(() => fromTemplate.value.filter((s) => s.teardownShot !== 'flow'))
const flowScenes = computed(() => fromTemplate.value.filter((s) => s.teardownShot === 'flow'))
const missingShots = computed(() => shotScenes.value.filter((s) => !s.mediaFile).length)
const noVoice = computed(() => fromTemplate.value.some((s) => !s.audioFile))

function name(t) {
  return (english.value ? t.name.en : t.name.vi) || t.id
}

async function write() {
  if ((props.project.scenes || []).some((s) => s.narration?.trim() || s.mediaFile)) {
    const ok = await ask({
      title: 'Viết kịch bản phân tích mới?',
      message: `${props.project.scenes.length} cảnh hiện có sẽ được thay bằng kịch bản mới về "${name(current.value)}".`,
      confirmLabel: 'Viết lại', danger: true,
    })
    if (!ok) return
  }
  emit('run', () => api.teardownStoryboard(props.project.id, picked.value, scenes.value))
}
</script>

<template>
  <div class="panel td">
    <h3><Icon name="cube" /> Phân tích cấu trúc · mô hình 3D có sẵn</h3>
    <p class="hint">
      Chọn một vật trong thư viện. Claude viết lời và chọn cho mỗi cảnh: cảnh 3D (tách lớp, mặt cắt, chuyển động),
      bản vẽ sáng chế gốc, hoặc tối đa 3 ảnh vẽ bằng Flow cho bối cảnh. Cảnh 3D quay bằng Blender trên máy, không tốn credit.
    </p>

    <div class="cards" role="radiogroup" aria-label="Vật thể">
      <label v-for="t in templates" :key="t.id" class="card" :class="{ on: picked === t.id }">
        <input v-model="picked" type="radio" name="teardown" :value="t.id" />
        <img v-if="t.patent?.image" :src="`/api/teardown/templates/${t.id}/patent`" alt="" loading="lazy" />
        <span class="cx">
          <b>{{ name(t) }}</b>
          <small v-if="t.patent">{{ t.patent.number }} · {{ t.patent.inventor }}</small>
          <small>{{ t.shots.length }} cảnh 3D</small>
        </span>
      </label>
      <p v-if="!templates.length" class="muted small">Thư viện chưa có mẫu nào.</p>
    </div>

    <div class="row" style="margin-top:10px">
      <div style="width:90px"><label>Số cảnh</label><input v-model.number="scenes" type="number" min="4" max="16" /></div>
      <span class="grow" />
      <button class="primary" :disabled="!picked || busy" @click="write"><Icon name="sparkles" /> Tạo kịch bản phân tích</button>
    </div>

    <template v-if="project.teardown && fromTemplate.length">
      <ol class="steps small">
        <li :class="{ done: !noVoice }">Tạo giọng đọc cho các cảnh (tab Âm thanh hoặc nút "Tạo giọng tất cả").</li>
        <li :class="{ done: shotScenes.length && !missingShots }">
          Dựng {{ shotScenes.length }} cảnh 3D / bản vẽ<span v-if="missingShots"> ({{ missingShots }} cảnh chưa có hình)</span>.
          Lần đầu Blender quay mất khoảng 15 phút, những lần sau dùng lại.
        </li>
        <li v-if="flowScenes.length" :class="{ done: flowScenes.every((s) => s.mediaFile) }">
          Vẽ {{ flowScenes.length }} cảnh bối cảnh bằng Flow (nút "Vẽ bằng Flow" ở tab Hình, chỉ vẽ cảnh còn thiếu).
        </li>
        <li>Xuất video.</li>
      </ol>
      <div class="row">
        <span class="grow" />
        <button :disabled="busy" @click="emit('run', () => api.teardownMedia(project.id))">
          <Icon name="cube" /> {{ missingShots ? 'Dựng cảnh 3D' : 'Dựng lại cảnh 3D' }}
        </button>
      </div>
    </template>
  </div>
</template>

<style scoped>
.td h3 { display: flex; align-items: center; gap: 6px; }
.cards { display: grid; grid-template-columns: repeat(auto-fill, minmax(220px, 1fr)); gap: 8px; }
.card { display: flex; gap: 10px; align-items: center; padding: 8px; border: 1px solid var(--line, #ddd); border-radius: 10px; cursor: pointer; }
.card.on { border-color: var(--accent, #2563eb); box-shadow: 0 0 0 2px color-mix(in srgb, var(--accent, #2563eb) 25%, transparent); }
.card input { position: absolute; opacity: 0; pointer-events: none; }
.card img { width: 48px; height: 70px; object-fit: cover; object-position: 50% 30%; border-radius: 4px; background: #fbf8f0; }
.cx { display: flex; flex-direction: column; gap: 2px; min-width: 0; }
.cx small { color: var(--muted); }
.steps { margin: 12px 0 8px; padding-left: 20px; color: var(--muted); }
.steps li { margin: 3px 0; }
.steps li.done { text-decoration: line-through; opacity: .7; }
</style>
