<script setup>
import { ref, computed, onMounted } from 'vue'
import { api } from '../api'
import { loadSfxKinds, byGroup } from '../sfx'

/** Settings: the sound-effect library, one audio file per kind of sound, shared by every video. */
const kinds = ref([])
const groups = ref([])
const sections = computed(() => byGroup(groups.value, kinds.value))
const busy = ref('')
const error = ref('')

async function load() {
  try {
    ;[kinds.value, groups.value] = await Promise.all([api.sfxList(), api.sfxGroups()])
  } catch (e) {
    error.value = e.message
  }
}

function pick(key) {
  const input = document.createElement('input')
  input.type = 'file'
  input.accept = 'audio/*,.mp3,.wav,.m4a,.aac,.ogg,.flac'
  input.onchange = async () => {
    if (!input.files[0]) return
    busy.value = key
    error.value = ''
    try {
      kinds.value = await api.sfxUpload(key, input.files[0])
      loadSfxKinds(true)
    } catch (e) {
      error.value = e.message
    } finally {
      busy.value = ''
    }
  }
  input.click()
}

async function remove(key) {
  busy.value = key
  try {
    kinds.value = await api.sfxDelete(key)
    loadSfxKinds(true)
  } catch (e) {
    error.value = e.message
  } finally {
    busy.value = ''
  }
}

onMounted(load)
</script>

<template>
  <section class="panel">
    <h2>Tiếng hiệu ứng</h2>
    <p class="muted small" style="margin-top:0">
      Mỗi loại tiếng một file, dùng chung cho mọi video. Khi viết kịch bản, Claude chọn tiếng cho từng cảnh
      (kiếm chém, mưa giông, bò kêu…); khi xuất video, tiếng được trộn nhỏ dưới giọng đọc. Loại nào chưa có file thì
      bỏ qua. Nên dùng file dài 5–30 giây, không có nhạc, lấy từ nguồn miễn phí bản quyền (VD Pixabay, Mixkit).
      <strong>{{ kinds.filter((k) => k.file).length }}/{{ kinds.length }}</strong> loại đã có file.
    </p>
    <p v-if="error" class="error">{{ error }}</p>
    <div v-for="g in sections" :key="g.key" class="group">
    <h3>{{ g.label }} <span class="muted small">{{ g.kinds.filter((k) => k.file).length }}/{{ g.kinds.length }}</span></h3>
    <div class="sfx-grid">
      <div v-for="k in g.kinds" :key="k.key" class="sfx" :class="{ has: k.file }">
        <div class="row" style="gap:6px">
          <strong class="grow">{{ k.label }}</strong>
          <code class="muted small">{{ k.key }}</code>
        </div>
        <div class="row" style="gap:6px; margin-top:6px">
          <audio v-if="k.file" :src="api.sfxFileUrl(k.key, k.file)" controls preload="none" class="grow" />
          <span v-else class="muted small grow">Chưa có file</span>
          <button class="small" :disabled="busy === k.key" @click="pick(k.key)">{{ k.file ? 'Đổi' : '⬆ Thêm' }}</button>
          <button v-if="k.file" class="small danger" :disabled="busy === k.key" @click="remove(k.key)">Xoá</button>
        </div>
      </div>
    </div>
    </div>
  </section>
</template>

<style scoped>
.group + .group { margin-top: 14px; }
.group h3 { font-size: 14px; margin: 0 0 6px; }
.sfx-grid { display: grid; grid-template-columns: repeat(auto-fill, minmax(300px, 1fr)); gap: 8px; }
.sfx { border: 1px solid var(--border); border-radius: 8px; padding: 8px 10px; }
.sfx.has { border-color: color-mix(in srgb, var(--accent) 50%, var(--border)); }
audio { height: 28px; min-width: 120px; }
.small { font-size: 12px; }
</style>
