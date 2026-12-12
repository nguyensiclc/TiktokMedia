<script setup>
import { ref, computed } from 'vue'
import { api, fileUrl } from '../api'
import ChannelPicker from './ChannelPicker.vue'

const props = defineProps({ project: Object, busy: Boolean })
const emit = defineEmits(['job', 'error', 'changed', 'reload'])

const visibility = ref('PRIVATE')
const scheduleAt = ref(nextEvening())
const endScreen = ref(true)
// A Short: no chapters, no custom thumbnail, no end screen.
const isShort = computed(() => props.project.kind === 'youtube-short')
const confirmPublic = ref(false)
const channelId = ref(props.project.youtubeChannelId || null)

const VIS = [
  { v: 'PRIVATE', label: 'Riêng tư', hint: 'Chỉ bạn xem. Nên chọn khi đăng thử để kiểm tra lại.' },
  { v: 'UNLISTED', label: 'Không công khai', hint: 'Ai có link mới xem được.' },
  { v: 'SCHEDULE', label: 'Lên lịch', hint: 'Tự công khai đúng giờ (giờ Việt Nam). 19:00–21:00 là giờ xem đông nhất.' },
  { v: 'PUBLIC', label: 'Công khai', hint: 'Đăng ngay cho mọi người.' }
]

function nextEvening() {
  const d = new Date()
  if (d.getHours() >= 17) d.setDate(d.getDate() + 1)
  const p = (n) => String(n).padStart(2, '0')
  return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())} 19:00`
}

const titleLen = computed(() => [...(props.project.youtubeTitle || '')].length)
const descLen = computed(() => [...(props.project.youtubeDescription || '')].length)
const thumbUrl = computed(() => props.project.youtubeThumbnail &&
  fileUrl(props.project.id, 'output', props.project.youtubeThumbnail, props.project.updatedAt))
const needsConfirm = computed(() => visibility.value === 'PUBLIC' || visibility.value === 'SCHEDULE')
const ready = computed(() => props.project.lastRender && props.project.youtubeTitle && (!needsConfirm.value || confirmPublic.value))
// One click: the server writes the title / thumbnail itself when they are missing.
const autoReady = computed(() => props.project.lastRender && (!needsConfirm.value || confirmPublic.value))

async function call(fn) {
  try { emit('job', await fn()) } catch (e) { emit('error', e.message) }
}

async function reletter() {
  try {
    await api.saveProject(props.project)
    await api.youtubeReletter(props.project.id)
    emit('reload')
  } catch (e) { emit('error', e.message) }
}

function post() {
  call(() => api.youtubePost(props.project.id, {
    visibility: visibility.value,
    scheduleAt: visibility.value === 'SCHEDULE' ? scheduleAt.value : null,
    endScreen: endScreen.value,
    channelId: channelId.value
  }))
  confirmPublic.value = false
}

async function postAuto() {
  try {
    await api.saveProject(props.project) // keep any text typed above
    emit('job', await api.youtubeAuto(props.project.id, {
      visibility: visibility.value,
      scheduleAt: visibility.value === 'SCHEDULE' ? scheduleAt.value : null,
      endScreen: endScreen.value,
      channelId: channelId.value
    }))
  } catch (e) { emit('error', e.message) }
  confirmPublic.value = false
}

async function copy(t) { try { await navigator.clipboard.writeText(t || '') } catch { /* ignore */ } }

const VIS_LABEL = Object.fromEntries(VIS.map((x) => [x.v, x.label]))
</script>

<template>
  <div class="panel">
    <h3>5 · Đăng YouTube{{ isShort ? ' Shorts' : '' }}</h3>

    <button class="small" :disabled="busy" @click="call(() => api.youtubeMeta(project.id))">
      <Icon name="sparkles" /> {{ isShort ? 'Claude viết tiêu đề, mô tả ngắn (#Shorts) & thẻ' : 'Claude viết tiêu đề, mô tả (có chương) & thẻ' }}
    </button>

    <label style="margin-top:8px">Tiêu đề · {{ titleLen }}/100</label>
    <div class="row">
      <input v-model="project.youtubeTitle" class="grow" maxlength="100" @input="emit('changed')" placeholder="Tiêu đề video YouTube" />
      <button class="small" title="Chép" @click="copy(project.youtubeTitle)"><Icon name="copy" /></button>
    </div>
    <label>Mô tả · {{ descLen }}/5000</label>
    <textarea v-model="project.youtubeDescription" rows="10" maxlength="5000" @input="emit('changed')"
              placeholder="Mở đầu, ⏱️ chương (0:00 …), địa danh, ghi chú, lời mời đăng ký, hashtag" />
    <div class="row" style="justify-content:flex-end"><button class="small" @click="copy(project.youtubeDescription)"><Icon name="copy" /> Chép mô tả</button></div>
    <label>Thẻ (cách nhau dấu phẩy)</label>
    <input v-model="project.youtubeTags" @input="emit('changed')" placeholder="người tiền sử, kỷ băng hà, …" />

    <template v-if="!isShort">
    <hr />
    <label>Ảnh thu nhỏ 1280×720</label>
    <textarea v-model="project.youtubeThumbPrompt" rows="3" @input="emit('changed')"
              placeholder="Ý tưởng hình (tiếng Anh) — Claude viết cùng mô tả" />
    <div class="row">
      <input v-model="project.youtubeThumbBig" class="grow" maxlength="12" placeholder="Chữ to (VD -30°C)" @input="emit('changed')" />
      <input v-model="project.youtubeThumbSmall" class="grow" maxlength="18" placeholder="Chữ nhỏ (VD SỐNG SAO?)" @input="emit('changed')" />
      <select v-model="project.youtubeThumbSide" style="width:auto" @change="emit('changed')">
        <option value="right">Chữ bên phải</option>
        <option value="left">Chữ bên trái</option>
      </select>
    </div>
    <div class="row" style="margin-top:6px">
      <button class="small" :disabled="busy || !project.youtubeThumbPrompt" @click="call(() => api.youtubeThumbnail(project.id))"><Icon name="image" /> Vẽ ảnh thu nhỏ (Flow)</button>
      <button class="small" :disabled="!project.youtubeThumbnail" @click="reletter">Đổi chữ (giữ hình)</button>
    </div>
    <img v-if="thumbUrl" :src="thumbUrl" class="thumb" alt="Ảnh thu nhỏ YouTube" />
    </template>

    <hr />
    <ChannelPicker v-model="channelId" platform="youtube" :language="project.language" />
    <label>Chế độ hiển thị</label>
    <div class="vis">
      <label v-for="o in VIS" :key="o.v" class="row chk"><input v-model="visibility" type="radio" :value="o.v" /> {{ o.label }}</label>
    </div>
    <div class="muted small">{{ VIS.find((o) => o.v === visibility).hint }}</div>
    <input v-if="visibility === 'SCHEDULE'" v-model="scheduleAt" placeholder="yyyy-MM-dd HH:mm" style="margin-top:6px" />
    <label v-if="!isShort" class="row chk"><input v-model="endScreen" type="checkbox" /> Thêm màn hình kết thúc (1 video + nút đăng ký)</label>
    <p v-else class="muted small">Short: không có ảnh thu nhỏ riêng và màn hình kết thúc; YouTube tự lấy một khung hình của video.</p>
    <label v-if="needsConfirm" class="row chk"><input v-model="confirmPublic" type="checkbox" />
      Tôi xác nhận {{ visibility === 'PUBLIC' ? 'công khai video ngay' : 'lên lịch công khai lúc ' + scheduleAt }}</label>
    <div class="muted small">
      App mở YouTube Studio bằng Chrome riêng của app, tải video + phụ đề .srt + ảnh thu nhỏ lên và điền: không dành cho trẻ em,
      không quảng cáo trả phí, không dùng nội dung AI giống thật, danh mục Giáo dục, {{ project.language === 'en' ? 'tiếng Anh' : 'tiếng Việt' }}. Hãy thoát Chrome của kênh trước khi bấm.
    </div>
    <div v-if="!project.lastRender" class="err small">Chưa có video. Hãy Render trước.</div>
    <button class="primary wide" :disabled="busy || !autoReady" @click="postAuto"
            title="Viết tiêu đề & mô tả nếu chưa có, vẽ ảnh thu nhỏ nếu chưa có, rồi đăng — không cần bấm từng bước">
      <Icon name="sparkles" /> Tự động: viết mô tả, vẽ ảnh thu nhỏ rồi đăng
    </button>
    <button class="wide" :disabled="busy || !ready" @click="post"><Icon name="send" /> Chỉ đăng (dùng tiêu đề & ảnh ở trên)</button>

    <div v-if="project.youtubePosts?.length" class="history">
      <div class="muted small" style="margin:10px 0 4px">Lịch sử đăng</div>
      <div v-for="(p, i) in project.youtubePosts" :key="i" class="row post">
        <span class="ok">●</span>
        <span class="grow small"><template v-if="p.channel">{{ p.channel }} · </template>{{ VIS_LABEL[p.visibility] || p.visibility }}<template v-if="p.scheduledAt"> {{ p.scheduledAt }}</template> · {{ p.file }}
          <template v-if="p.message"> — {{ p.message }}</template></span>
        <a v-if="p.url" :href="p.url" target="_blank" class="small">{{ p.url }}</a>
      </div>
    </div>
  </div>
</template>

<style scoped>
hr { border: 0; border-top: 1px solid var(--border); margin: 12px 0; }
.chk { gap: 6px; color: var(--text); font-size: 13px; margin: 4px 0; flex-wrap: nowrap; }
.chk input { width: auto; flex-shrink: 0; }
.vis { display: flex; gap: 14px; flex-wrap: wrap; }
.thumb { width: 100%; border-radius: 8px; margin-top: 8px; }
.wide { width: 100%; margin-top: 8px; }
.post { padding: 3px 0; border-bottom: 1px solid var(--border); gap: 6px; }
.small { font-size: 12px; }
</style>
