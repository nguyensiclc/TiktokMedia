<script setup>
// Picks the YouTube / TikTok channel a post goes to, shows whether its Chrome profile is signed in, and opens
// Chrome on that profile to sign in. v-model = channel id.
import { ref, computed, onMounted } from 'vue'
import { api } from '../api'

const props = defineProps({
  platform: { type: String, required: true }, // youtube | tiktok
  modelValue: String,
  language: { type: String, default: 'vi' },
})
const emit = defineEmits(['update:modelValue'])

const all = ref([])
const hint = ref('')
const error = ref('')
const list = computed(() => all.value.filter((c) => c.platform === props.platform))
// Same rule as the server: the chosen channel, else the first one in the language, else the first one.
const current = computed(() => list.value.find((c) => c.id === props.modelValue)
  || list.value.find((c) => c.language === props.language) || list.value[0])

async function load() {
  try { all.value = await api.channels() } catch (e) { error.value = e.message }
}
onMounted(load)

function pick(id) {
  emit('update:modelValue', id)
}

async function login() {
  error.value = ''
  try {
    hint.value = (await api.channelLogin(current.value.id)).hint
  } catch (e) { error.value = e.message }
}

const label = (c) => (c.name || c.id) + (c.language === 'en' ? ' · tiếng Anh' : '')
</script>

<template>
  <div class="chan">
    <div class="row">
      <label class="small" style="margin:0">Kênh</label>
      <select class="grow" :value="current?.id" @change="pick($event.target.value)" :aria-label="'Kênh ' + platform">
        <option v-for="c in list" :key="c.id" :value="c.id">{{ label(c) }}</option>
      </select>
      <button class="small" type="button" :disabled="!current" @click="login"><Icon name="key" /> Đăng nhập</button>
      <button class="small" type="button" title="Cập nhật trạng thái" @click="load">↻</button>
    </div>
    <div v-if="current" class="small muted">
      <template v-if="current.chromeOpen"><span class="warn">●</span> Chrome đang mở với kênh này: thoát Chrome (Cmd+Q) trước khi đăng.</template>
      <template v-else-if="current.signedIn === true"><span class="ok">●</span> Đã đăng nhập</template>
      <template v-else-if="current.signedIn === false"><span class="err">●</span> Chưa đăng nhập: bấm Đăng nhập</template>
      <template v-else>Không kiểm tra được trạng thái đăng nhập</template>
      · <router-link :to="{ path: '/settings', query: { tab: 'publish' } }">Quản lý kênh</router-link>
    </div>
    <div v-if="!list.length" class="small err">Chưa có kênh nào: thêm trong Cài đặt → Đăng bài.</div>
    <div v-if="hint" class="small muted">{{ hint }}</div>
    <div v-if="error" class="small err">{{ error }}</div>
  </div>
</template>

<style scoped>
.chan { display: grid; gap: 4px; margin: 6px 0; }
.chan select { width: auto; min-width: 0; }
</style>
