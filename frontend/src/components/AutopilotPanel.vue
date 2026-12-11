<script setup>
import { ref, computed, watch } from 'vue'
import { api } from '../api'
import { confirmNoDuplicates } from '../dupes'

/** Adds topics to the posts list: one new project per topic, posted at the chosen times by the background queue. */
const emit = defineEmits(['added', 'error'])
const topics = ref('')
const target = ref(null) // no default: tiktok = swipe photos, youtube = narrated video; the user confirms one
const ytVisibility = ref('PRIVATE')
const niche = ref('history')
const scenes = ref(34)
const privacy = ref('SELF_ONLY')
const aiLabel = ref(true)
const chibi = ref(false)
const draft = ref(true)
const schedule = ref(true)
const startAt = ref(defaultStart())
const interval = ref(24)
const busy = ref(false)

const NICHES = [
  { id: 'history', label: 'Lịch sử · chiến tranh', scenes: 34 },
  { id: 'story', label: 'Truyện · cổ tích', scenes: 12 },
  { id: 'explainer', label: 'Giải thích · khám phá', scenes: 34 },
]
// Scenes of a YouTube video: an explainer runs long, a history video stays near 160 seconds.
const YT_SCENES = { history: 18, story: 12, explainer: 60 }
const YT_VIEW = [
  { id: 'PRIVATE', label: 'Riêng tư', hint: 'Chỉ bạn xem: xem lại trong YouTube Studio rồi tự công khai.' },
  { id: 'UNLISTED', label: 'Không công khai', hint: 'Ai có link mới xem được.' },
  { id: 'PUBLIC', label: 'Công khai', hint: 'Mọi người xem được ngay khi đăng xong.' },
]
const yt = computed(() => target.value === 'youtube')
const ytLang = ref('vi') // narration language of YouTube videos: vi (VieNeu) or en (Kokoro)

// Channel the posts go to. A YouTube channel decides the narration language; changing the language picks a
// channel in it.
const channels = ref([])
const channelId = ref('')
api.channels().then((c) => { channels.value = c; fixChannel() }).catch(() => {})
const targetChannels = computed(() => channels.value.filter((c) => c.platform === (yt.value ? 'youtube' : 'tiktok')))
function fixChannel() {
  const list = targetChannels.value
  const cur = list.find((c) => c.id === channelId.value)
  const lang = yt.value ? ytLang.value : 'vi'
  if (!cur || (yt.value && cur.language !== lang)) {
    channelId.value = (list.find((c) => c.language === lang) || list[0])?.id || ''
  }
}
function pickChannel(id) {
  channelId.value = id
  const c = targetChannels.value.find((x) => x.id === id)
  if (yt.value && c) ytLang.value = c.language
}
watch([ytLang, target], fixChannel)
const maxScenes = computed(() => (yt.value ? 200 : 34))
const VIEW = [
  { id: 'SELF_ONLY', label: 'Chỉ mình tôi' },
  { id: 'FRIENDS', label: 'Bạn bè' },
  { id: 'PUBLIC', label: 'Mọi người' },
]
const INTERVALS = [
  { h: 6, label: '6 giờ' }, { h: 12, label: '12 giờ' }, { h: 24, label: '1 ngày' }, { h: 48, label: '2 ngày' }, { h: 168, label: '1 tuần' },
]
const list = computed(() => topics.value.split('\n').map((t) => t.trim()).filter(Boolean))

/** Tomorrow 19:00 local, as the value of an <input type="datetime-local">. */
function defaultStart() {
  const d = new Date()
  d.setDate(d.getDate() + 1)
  d.setHours(19, 0, 0, 0)
  return toLocalInput(d)
}
function toLocalInput(d) {
  const p = (n) => String(n).padStart(2, '0')
  return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())}T${p(d.getHours())}:${p(d.getMinutes())}`
}
const preview = computed(() => {
  if ((!yt.value && draft.value) || !schedule.value || !startAt.value) return []
  const t0 = new Date(startAt.value).getTime()
  return list.value.slice(0, 3).map((t, i) => new Date(t0 + i * interval.value * 3600e3))
})
const fmt = (d) => d.toLocaleString('vi-VN', { weekday: 'short', day: '2-digit', month: '2-digit', hour: '2-digit', minute: '2-digit' })

function pickNiche(n) {
  niche.value = n.id
  scenes.value = yt.value ? YT_SCENES[n.id] : n.scenes
}
function pickTarget(t) {
  target.value = t
  if (t === 'youtube' && niche.value === 'history' && scenes.value === 34) niche.value = 'explainer'
  pickNiche(NICHES.find((n) => n.id === niche.value))
}

async function add() {
  if (!target.value) { emit('error', 'Hãy chọn loại bài trước khi thêm'); return }
  busy.value = true
  try {
    if (!(await confirmNoDuplicates(list.value))) return
    const noDraft = yt.value || !draft.value
    const created = await api.post('/api/queue', {
      topics: topics.value, niche: niche.value, scenes: scenes.value, privacy: privacy.value, aiLabel: aiLabel.value, chibi: chibi.value,
      draft: !yt.value && draft.value, target: target.value, youtubeVisibility: ytVisibility.value,
      language: yt.value ? ytLang.value : 'vi',
      channelId: channelId.value || null,
      startAt: noDraft && schedule.value && startAt.value ? new Date(startAt.value).toISOString() : '',
      intervalHours: interval.value,
    })
    topics.value = ''
    emit('added', created)
  } catch (e) {
    emit('error', e.message)
  } finally {
    busy.value = false
  }
}
</script>

<template>
  <div class="panel add">
    <h3><Icon name="plus" /> Thêm bài vào danh sách đăng</h3>
    <div class="opts">
      <span class="muted small">Chọn loại bài</span>
      <div class="seg" role="radiogroup" aria-label="Loại bài">
        <label :class="{ on: target === 'tiktok' }"><input type="radio" name="add-target" :checked="target === 'tiktok'" @change="pickTarget('tiktok')" /> List ảnh TikTok</label>
        <label class="off" title="Video TikTok chưa có trong danh sách đăng tự động: tạo bằng Dự án thủ công"><input type="radio" name="add-target" disabled /> Video TikTok</label>
        <label :class="{ on: yt }"><input type="radio" name="add-target" :checked="yt" @change="pickTarget('youtube')" /> Video YouTube</label>
      </div>
    </div>
    <template v-if="target">
    <p v-if="!yt" class="muted small">
      Mỗi dòng một chủ đề. App tự tạo dự án, viết kịch bản, tạo hình bằng Flow, xuất ảnh 3:4, viết caption, rồi đăng
      lên TikTok: lưu vào bản nháp ngay khi xong, hoặc đăng đúng giờ hẹn.
    </p>
    <p v-else class="muted small">
      Mỗi dòng một chủ đề. App tự viết kịch bản, tạo hình bằng Flow, tạo giọng {{ ytLang === 'en' ? 'tiếng Anh bằng Kokoro' : 'VieNeu' }},
      xuất video có phụ đề, viết tiêu đề &amp; mô tả, vẽ ảnh thu nhỏ rồi tải lên YouTube Studio đúng giờ hẹn. Chrome của app phải đóng lúc đăng.
    </p>
    <div v-if="yt" class="opts">
      <span class="muted small">Lời đọc</span>
      <div class="seg" role="radiogroup" aria-label="Ngôn ngữ lời đọc">
        <label :class="{ on: ytLang === 'vi' }"><input v-model="ytLang" type="radio" name="add-lang" value="vi" /> Tiếng Việt</label>
        <label :class="{ on: ytLang === 'en' }"><input v-model="ytLang" type="radio" name="add-lang" value="en" /> Tiếng Anh</label>
      </div>
      <span v-if="ytLang === 'en'" class="muted small">Chủ đề có thể gõ tiếng Việt: kịch bản vẫn viết bằng tiếng Anh.</span>
    </div>
    <div v-if="targetChannels.length > 1" class="opts">
      <span class="muted small">Kênh</span>
      <select :value="channelId" style="width:auto" aria-label="Kênh đăng" @change="pickChannel($event.target.value)">
        <option v-for="c in targetChannels" :key="c.id" :value="c.id">{{ c.name || c.id }}{{ c.language === 'en' ? ' · tiếng Anh' : '' }}</option>
      </select>
    </div>
    <textarea v-model="topics" rows="3" placeholder="VD:&#10;Ngô Quyền và trận Bạch Đằng năm 938&#10;Quang Trung đại phá quân Thanh năm 1789" />
    <div class="opts">
      <div class="seg" role="radiogroup" aria-label="Ngách nội dung">
        <label v-for="n in NICHES" :key="n.id" :class="{ on: niche === n.id }">
          <input type="radio" name="add-niche" :checked="niche === n.id" @change="pickNiche(n)" /> {{ n.label }}
        </label>
      </div>
      <label class="inl">Số cảnh <input v-model.number="scenes" type="number" min="1" :max="maxScenes" style="width:70px" /></label>
      <label class="inl" title="Nhân vật đầu to, mắt to, thân nhỏ dễ thương (2–3 đầu)"><input v-model="chibi" type="checkbox" /> Nhân vật chibi dễ thương</label>
    </div>
    <div v-if="!yt" class="opts">
      <span class="muted small">Khi xong</span>
      <div class="seg" role="radiogroup" aria-label="Khi chuẩn bị xong">
        <label :class="{ on: draft }"><input v-model="draft" type="radio" name="add-mode" :value="true" /> Lưu nháp TikTok</label>
        <label :class="{ on: !draft }"><input v-model="draft" type="radio" name="add-mode" :value="false" /> Đăng lên TikTok</label>
      </div>
      <span v-if="draft" class="muted small">Không đăng gì: bài nằm trong Bản nháp của TikTok Studio, bạn tự đăng sau.</span>
    </div>
    <div v-if="yt || !draft" class="opts">
      <label class="row chk"><input v-model="schedule" type="checkbox" /> Hẹn giờ đăng</label>
      <template v-if="schedule">
        <label class="inl">Bài đầu <input v-model="startAt" type="datetime-local" /></label>
        <label class="inl">mỗi bài cách
          <select v-model.number="interval"><option v-for="o in INTERVALS" :key="o.h" :value="o.h">{{ o.label }}</option></select>
        </label>
      </template>
      <span v-else class="muted small">Chỉ chuẩn bị sẵn, bấm "Đăng ngay" trong danh sách khi muốn đăng.</span>
    </div>
    <div v-if="yt" class="opts">
      <span class="muted small">Chế độ YouTube</span>
      <div class="seg" role="radiogroup" aria-label="Chế độ YouTube">
        <label v-for="v in YT_VIEW" :key="v.id" :class="{ on: ytVisibility === v.id }">
          <input v-model="ytVisibility" type="radio" name="add-ytview" :value="v.id" /> {{ v.label }}
        </label>
      </div>
      <span class="muted small">{{ YT_VIEW.find((v) => v.id === ytVisibility).hint }}</span>
    </div>
    <div v-else class="opts">
      <span class="muted small">Ai được xem</span>
      <div class="seg" role="radiogroup" aria-label="Ai được xem">
        <label v-for="v in VIEW" :key="v.id" :class="{ on: privacy === v.id }">
          <input v-model="privacy" type="radio" name="add-view" :value="v.id" /> {{ v.label }}
        </label>
      </div>
      <label class="row chk"><input v-model="aiLabel" type="checkbox" /> Nhãn "Nội dung do AI tạo"</label>
    </div>
    <div class="row">
      <span class="muted small grow">
        {{ list.length }} chủ đề<template v-if="preview.length">: {{ preview.map(fmt).join(' · ') }}{{ list.length > 3 ? ' …' : '' }}</template>
      </span>
      <button class="primary" :disabled="!list.length || busy" @click="add"><Icon name="plus" /> Thêm vào danh sách</button>
    </div>
    </template>
    <p v-else class="muted small">Chọn một loại bài để tiếp tục. Video TikTok chưa có trong danh sách đăng: hãy tạo bằng "Dự án thủ công".</p>
  </div>
</template>

<style scoped>
.add { display: grid; gap: 10px; }
.add h3 { margin: 0; display: flex; align-items: center; gap: 6px; }
.add p { margin: 0; }
.opts { display: flex; flex-wrap: wrap; align-items: center; gap: 8px 16px; }
.seg { display: flex; flex-wrap: wrap; gap: 2px; padding: 2px; border-radius: 8px; background: var(--fill); }
.seg label { display: inline-flex; align-items: center; padding: 4px 12px; border-radius: 6px; font-size: 13px; cursor: pointer; margin: 0; }
.seg label.off { opacity: .45; cursor: not-allowed; }
.seg label.on { background: var(--panel); box-shadow: 0 1px 2px rgba(0, 0, 0, .14), 0 0 0 .5px rgba(0, 0, 0, .06); font-weight: 600; }
.seg input { position: absolute; opacity: 0; width: 1px; height: 1px; }
.seg label:has(input:focus-visible) { outline: 2px solid var(--accent); outline-offset: 2px; }
.inl { display: flex; align-items: center; gap: 6px; font-size: 13px; margin: 0; }
.inl input, .inl select { width: auto; }
.chk { gap: 6px; font-size: 13px; margin: 0; }
.chk input { width: auto; }
</style>
