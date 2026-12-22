<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import * as echarts from 'echarts'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import type { UploadRequestOptions } from 'element-plus'
import { imageUploading as uploading, uploadAdminImage } from '../utils/imageUpload'
import api from '../api'
import AmapLocationPicker from '../components/AmapLocationPicker.vue'
import RichTextEditor from '../components/RichTextEditor.vue'
import QuestionnaireResults from '../components/QuestionnaireResults.vue'
import AdminPasswordDialog from '../components/AdminPasswordDialog.vue'
import { useSession } from '../stores/session'
import { formatDateTime, isDateTimeField } from '../utils/dateTime'
import { getAdminStorage } from '../utils/adminStorage'
import { resolveApiPath } from '../utils/apiPath'

const props = defineProps<{ module: string }>()
const router = useRouter()
const session = useSession()
const loading = ref(false)
const rows = ref<any[]>([])
const selectedOrders = ref<any[]>([])
const ordersTable = ref<any>()
const ordersPhone = ref('')
const ordersProductName = ref('')
const userCreatedRange = ref<string[]>([])
const activityStatuses = ref<string[]>(['DRAFT', 'PUBLISHED'])
const page = ref(1)
const pageSize = ref(20)
const total = ref(0)
const selectedIds = ref<Set<number>>(new Set())
const selectedProducts = ref<any[]>([])
const activities = ref<any[]>([])
const dashboard = ref<any>({})
const dialog = ref(false)
const dialogMode = ref('')
const editFormRef = ref<any>(null)
const activeQrTaskKey = ref('')
const productFormRules = {
  name: [{ validator: (_rule: any, value: unknown, callback: (error?: Error) => void) => String(value || '').trim() ? callback() : callback(new Error('请输入商品名称')), trigger: ['blur', 'change'] }],
  coverUrl: [{ validator: (_rule: any, value: unknown, callback: (error?: Error) => void) => String(value || '').trim() ? callback() : callback(new Error('请上传商品图片')), trigger: ['blur', 'change'] }]
}
const questionnaireFormRules = {
  startTime: [{ validator: (_rule: any, value: unknown, callback: (error?: Error) => void) => String(value || '').trim() ? callback() : callback(new Error('请选择问卷开始时间')), trigger: ['blur', 'change'] }],
  endTime: [{ validator: (_rule: any, value: unknown, callback: (error?: Error) => void) => String(value || '').trim() ? callback() : callback(new Error('请选择问卷结束时间')), trigger: ['blur', 'change'] }]
}
const editing = reactive<any>({})
const search = ref('')
const qr = ref('')
const qrImageUrl = ref('')
const dashboardDimension = ref('month')
const dashboardTrend = ref<any>(null)
const dashboardChartEl = ref<HTMLElement | null>(null)
let dashboardChart: echarts.ECharts | null = null
const resultsDialog = ref(false)
const resultsQuestionnaire = ref<any | null>(null)
const userDetailDialog = ref(false)
const userDetail = ref<any | null>(null)
const userDetailLoading = ref(false)
const passwordDialog = ref(false)
const productTypeDialog = ref(false)
const importInput = ref<HTMLInputElement | null>(null)
const qrImageInput = ref<HTMLInputElement | null>(null)
const qrTask = ref<any>(null)
const qrTaskLoading = ref(false)
let qrTaskTimer: number | null = null
const importKind = ref<'coupon' | 'questions'>('coupon')
const couponRows = computed(() => {
  const existing = (editing.existingCouponCodes || []).map((row: any) => ({ ...row, pending: false }))
  const pending = (editing.couponCodes || []).map((code: string, index: number) => ({
    id: `pending-${index}`,
    code_value: code,
    status: 'NEW',
    pending: true,
    pendingIndex: index
  }))
  return [...existing, ...pending]
})
const reviewDialog = ref(false)
const reviewActivity = ref<any>(null)
const reviewRows = ref<any[]>([])
const reviewSelected = ref<any[]>([])
const reviewName = ref('')
const reviewSchool = ref('')
const reviewLoading = ref(false)
const reviewNoteRow = ref<any>(null)
const reviewNoteDialog = ref(false)
const reviewNoteText = ref('')
const questionnaires = ref<any[]>([])

const menus = [
  ['dashboard', '数据概览'], ['users', '用户管理'], ['activities', '活动管理'],
  ['questionnaires', '问卷管理'], ['products', '商品与库存'], ['orders', '兑换订单'],
  ['points', '积分明细'], ['content', '展示内容'], ['banners', '首页 banner 配置']
]
const visibleMenus = computed(() => session.orderOnly ? menus.filter(x => x[0] === 'orders') : menus)
const title = computed(() => menus.find(x => x[0] === props.module)?.[1] || '工作台')
const columns = computed(() => {
  const preferred: Record<string, string[]> = {
    users: ['nickname', 'phone', 'points', 'status', 'created_at'],
    activities: ['id', 'title', 'signup_start', 'start_time', 'checkin_mode', 'participant_limit', 'status', 'registrations', 'checkins'],
    questionnaires: ['id', 'name', 'reward_points', 'start_time', 'end_time', 'status', 'pinned', 'submissions'],
    products: ['id', 'name', 'product_type', 'sort_order', 'points_cost', 'stock', 'locked_stock', 'redeemed_stock', 'status'],
    orders: ['order_no', 'product_name', 'nickname', 'phone', 'points', 'expire_at', 'status', 'operator_name'],
    points: ['nickname', 'phone', 'amount', 'balance', 'type', 'remark', 'created_at'],
    content: ['title', 'content', 'updated_at'],
    banners: ['image_url', 'start_time', 'end_time', 'link_type', 'activity_title', 'questionnaire_name', 'enabled', 'sort_order']
  }
  return preferred[props.module] || Object.keys(rows.value[0] || {})
})
const columnLabels: Record<string, Record<string, string>> = {
  users: { id: '用户编号', nickname: '用户昵称', phone: '手机号', points: '可用积分', status: '账号状态', created_at: '注册时间' },
  activities: { id: '活动编号', title: '活动名称', signup_start: '报名开始', start_time: '活动开始', checkin_mode: '签到方式', participant_limit: '限制人数', status: '活动状态', registrations: '报名人数', checkins: '签到人数' },
  questionnaires: { id: '问卷编号', name: '问卷名称', reward_points: '奖励积分', start_time: '开始时间', end_time: '结束时间', status: '问卷状态', pinned: '是否置顶', submissions: '提交数量' },
  products: { id: '商品编号', name: '商品名称', product_type: '商品类型', sort_order: '排序', points_cost: '所需积分', stock: '可用库存', locked_stock: '锁定库存', redeemed_stock: '已兑换数量', status: '商品状态' },
  orders: { order_no: '订单编号', product_name: '商品名称', nickname: '用户昵称', phone: '手机号', points: '消耗积分', expire_at: '领取截止', status: '订单状态', operator_name: '操作人' },
  points: { nickname: '用户昵称', phone: '手机号', amount: '积分变动', balance: '积分余额', type: '变动类型', remark: '变动说明', created_at: '记录时间' },
  content: { title: '名称', content: '值', updated_at: '修改时间' },
  banners: { image_url: '图片', start_time: '开始时间', end_time: '结束时间', link_type: '关联类型', activity_title: '关联活动', questionnaire_name: '关联问卷', enabled: '启用', sort_order: '排序' }
}
const valueLabels: Record<string, string> = {
  ACTIVE: '正常', DRAFT: '草稿', PUBLISHED: '已发布', OFFLINE: '已下架', ENDED: '已结束',
  ON_SALE: '已上架', SCHEDULED: '待上线', PENDING: '待核销', PICKED_UP: '已核销', CANCELED: '已取消',
  REGISTER: '注册奖励', PROFILE: '完善信息奖励', DAILY_CHECKIN: '每日签到', QUESTIONNAIRE: '问卷奖励', ACTIVITY: '活动奖励',
  EXCHANGE: '兑换扣减', ADMIN_ADD: '管理员增加', ADMIN_SUBTRACT: '管理员扣减', EXPIRED: '过期清零', EXCHANGE_CANCEL: '兑换退还',
  BANNER: '轮播图', ABOUT: '关于我们', RULES: '积分规则', SERVICE: '服务点', PRODUCT_NOTICE: '商品详情温馨提示', ORDER_SUCCESS: '兑换成功提示', ORDER_RECORD: '兑换记录提示', REWARD_PROFILE: '完善信息奖励积分', REWARD_DAILY_CHECKIN: '每日签到奖励积分',
  QR: '二维码签到', BOTH: '二维码+定位签到', PHYSICAL: '实体商品', METRO_COUPON: '二维码券', BARCODE_COUPON: '条形码券', COFFEE_COUPON: '兑换券', PENDING_REVIEW: '已报名待审核', REGISTERED: '已报名', REJECTED: '报名失败', CHECKED_IN: '已签到', NONE: '无', ACTIVITY: '活动', QUESTIONNAIRE: '调查问卷', DEFAULT_ACTIVITY_IMAGE: '活动默认图', DEFAULT_QUESTIONNAIRE_IMAGE: '问卷默认图'
}
function columnLabel(field: string) { return columnLabels[props.module]?.[field] || field }
function tableColumnWidth(field: string) {
  const widths: Record<string, Record<string, number>> = {
    activities: { id: 76, title: 160, signup_start: 135, start_time: 135, checkin_mode: 120, participant_limit: 92, status: 96, registrations: 92, checkins: 92 },
    questionnaires: { id: 76, name: 160, reward_points: 88, start_time: 135, end_time: 135, status: 96, pinned: 88, submissions: 92 }
  }
  return widths[props.module]?.[field]
}
function displayValue(field: string, value: any) {
  if (value === null || value === undefined || value === '') return '-'
  if (['enabled', 'pinned'].includes(field)) return value ? '是' : '否'
  if (field === 'content') return String(value).replace(/<[^>]+>/g, ' ').replace(/\s+/g, ' ').trim() || '-'
  if (isDateTimeField(field)) return formatDateTime(value)
  return valueLabels[String(value)] || value
}
const uploadHeaders = computed(() => ({ Authorization: `Bearer ${getAdminStorage('adminToken') || ''}` }))

async function load() {
  loading.value = true
  try {
    if (props.module === 'dashboard') {
      dashboard.value = await api.get('/admin/dashboard')
      await loadDashboardTrend()
    }
    else {
      if (props.module === 'orders') {
        selectedOrders.value = []
        ordersTable.value?.clearSelection()
      }
      const params: any = props.module === 'users' ? { phone: search.value, page: page.value, pageSize: pageSize.value, createdStart: userCreatedRange.value[0] || '', createdEnd: userCreatedRange.value[1] || '' } : props.module === 'orders' ? { phone: ordersPhone.value.trim(), productName: ordersProductName.value.trim(), page: page.value, pageSize: pageSize.value } : props.module === 'points' ? { page: page.value, pageSize: pageSize.value } : props.module === 'activities' ? { statuses: activityStatuses.value, page: page.value, pageSize: pageSize.value } : props.module === 'products' ? { name: search.value, page: page.value, pageSize: pageSize.value } : props.module === 'questionnaires' ? { page: page.value, pageSize: pageSize.value } : {}
      const result: any = await api.get(`/admin/${props.module}`, { params })
      if (['users', 'orders', 'points', 'activities', 'questionnaires', 'products'].includes(props.module) && result?.items) { rows.value = result.items; total.value = result.total }
      else rows.value = result?.items || result
      if (props.module === 'content') rows.value = rows.value.filter((row: any) => row.content_type !== 'BANNER')
      if (props.module === 'banners') { await loadAllActivityOptions(); await loadAllQuestionnaireOptions() }
    }
  } catch (e: any) { ElMessage.error(e.message) } finally { loading.value = false }
}
async function loadDashboardTrend() {
  dashboardTrend.value = await api.get('/admin/dashboard/trends', { params: { dimension: dashboardDimension.value } })
  await nextTick()
  if (!dashboardChartEl.value || !dashboardTrend.value) return
  if (dashboardChart && dashboardChart.getDom() !== dashboardChartEl.value) {
    dashboardChart.dispose()
    dashboardChart = null
  }
  dashboardChart ||= echarts.init(dashboardChartEl.value)
  dashboardChart.setOption({
    tooltip: { trigger: 'axis' },
    legend: { top: 0, data: ['新增用户数', '活跃用户数', '活动报名人数'] },
    grid: { left: 46, right: 24, top: 48, bottom: 34 },
    xAxis: { type: 'category', boundaryGap: false, data: dashboardTrend.value.labels },
    yAxis: { type: 'value', minInterval: 1 },
    series: [
      { name: '新增用户数', type: 'line', smooth: true, symbol: 'circle', data: dashboardTrend.value.newUsers },
      { name: '活跃用户数', type: 'line', smooth: true, symbol: 'circle', data: dashboardTrend.value.activeUsers },
      { name: '活动报名人数', type: 'line', smooth: true, symbol: 'circle', data: dashboardTrend.value.registrations }
    ]
  })
}
function resizeDashboardChart() { dashboardChart?.resize() }
function disposeDashboardChart() {
  dashboardChart?.dispose()
  dashboardChart = null
}
function go(key: string) { router.push('/' + key) }
function resetEditing() { Object.keys(editing).forEach(k => delete editing[k]) }
function normalizeDateTime(value: unknown) {
  if (!value) return ''
  return String(value).replace('T', ' ').replace(/\.\d+.*$/, '').slice(0, 19)
}
function normalizeRichText(value: unknown) {
  const text = String(value || '').trim()
  if (!text) return '<p><br></p>'
  if (/<[a-z][\s\S]*>/i.test(text)) return text
  const escaped = text.replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;')
  return `<p>${escaped.replace(/\n/g, '<br>')}</p>`
}
function create() {
  if (props.module === 'banners' && rows.value.length >= 4) {
    ElMessage.warning('banner最多4个')
    return
  }
  if (props.module === 'products') { productTypeDialog.value = true; return }
  resetEditing()
  Object.assign(editing, { status: props.module === 'activities' ? 'PUBLISHED' : 'DRAFT', enabled: true, sortOrder: 0 })
  if (props.module === 'activities') Object.assign(editing, { points: 100, checkinMode: 'QR', checkinRadiusM: 200, reviewRequired: false, participantLimit: 0, description: '<p><br></p>' })
  if (props.module === 'questionnaires') Object.assign(editing, { questions: [], pinned: false, rewardPoints: 100 })
  if (props.module === 'banners') Object.assign(editing, { imageUrl: '', startTime: '', endTime: '', linkType: 'NONE', activityId: null, questionnaireId: null, enabled: true, sortOrder: rows.value.length })
  dialogMode.value = 'create'
  dialog.value = true
}
function beginProductCreate(productType: string) {
  productTypeDialog.value = false
  resetEditing()
  localStorage.removeItem(qrTaskStorageKey('new'))
  activeQrTaskKey.value = `new-${Date.now()}-${Math.random().toString(36).slice(2, 8)}`
  Object.assign(editing, { productType, status: 'ON_SALE', stock: 0, pointsCost: 0, sortOrder: 0, publishMode: 'IMMEDIATE', publishAt: '', perUserLimit: 1, claimPeriod: productType === 'PHYSICAL' ? 'LIFETIME' : 'DAILY', existingCouponCodes: [], couponCodes: [], description: '<p><br></p>' })
  dialogMode.value = 'create'
  dialog.value = true
  stopQrTaskPolling()
  qrTask.value = null
  nextTick(() => editFormRef.value?.clearValidate())
}
async function edit(row: any) {
  stopQrTaskPolling()
  qrTask.value = null
  activeQrTaskKey.value = String(row.id)
  resetEditing()
  let source = row
  if (props.module === 'questionnaires') source = await api.get(`/admin/questionnaires/${row.id}`)
  if (props.module === 'banners') source = await api.get(`/admin/banners/${row.id}`)
  let existingCouponCodes: any[] = []
  if (props.module === 'products' && row.product_type !== 'PHYSICAL') existingCouponCodes = await api.get(`/admin/products/${row.id}/coupon-codes`)
  Object.assign(editing, source, {
    coverUrl: source.cover_url, signupStart: normalizeDateTime(source.signup_start), signupEnd: normalizeDateTime(source.signup_end),
    startTime: normalizeDateTime(source.start_time), endTime: normalizeDateTime(source.end_time), placeName: source.place_name,
    pointsCost: source.points_cost, imageUrl: source.image_url, contentType: source.content_type,
    popupImageUrl: source.popup_image_url, popupTitle: source.popup_title, headerTitle: source.header_title,
    pinned: !!source.pinned, reviewRequired: !!source.review_required, participantLimit: source.participant_limit ?? 0,
    rewardPoints: source.reward_points ?? source.rewardPoints ?? 100,
    productType: source.product_type || 'PHYSICAL', sortOrder: source.sort_order ?? 0, publishMode: source.publish_mode || 'IMMEDIATE', publishAt: normalizeDateTime(source.publish_at), perUserLimit: source.per_user_limit ?? 1, claimPeriod: source.claim_period || 'LIFETIME', existingCouponCodes, couponCodes: [],
    activityId: source.activity_id ?? source.activityId, questionnaireId: source.questionnaire_id ?? source.questionnaireId, linkType: source.link_type || (source.activity_id ? 'ACTIVITY' : 'NONE'), checkinMode: source.checkin_mode || 'QR', checkinRadiusM: source.checkin_radius_m || 200,
    description: ['activities', 'products'].includes(props.module) ? normalizeRichText(source.description) : source.description
  })
  if (['REWARD_PROFILE', 'REWARD_DAILY_CHECKIN'].includes(source.content_type)) {
    editing.rewardPoints = Number(String(source.content || '').replace(/<[^>]+>/g, '').trim()) || (source.content_type === 'REWARD_PROFILE' ? 100 : 10)
  }
  if (source.questions) editing.questions = source.questions.filter((q: any) => !source.hasResponses || !q.deleted_at).map((q: any) => {
    const allowOther = !!q.allow_other
    const rawOptions = typeof q.options_json === 'string' ? JSON.parse(q.options_json) : (q.options || [])
    const options = allowOther && !rawOptions.includes('其他') ? [...rawOptions, '其他'] : rawOptions
    return { ...q, questionType: q.question_type, allowOther, options, existingOptionCount: source.hasResponses && q.id ? options.length : 0 }
  })
  dialogMode.value = 'edit'
  dialog.value = true
  nextTick(() => editFormRef.value?.clearValidate())
  if (props.module === 'products' && editing.productType === 'METRO_COUPON') resumeQrTask(String(editing.id))
}
async function save() {
  try {
    if (props.module === 'products') {
      const valid = await editFormRef.value?.validate().then(() => true).catch(() => false)
      if (!valid) return
    }
    const body = { ...editing }
    if (props.module === 'banners') {
      if (!body.imageUrl) throw new Error('请上传 banner 图片')
      if (!body.startTime || !body.endTime) throw new Error('请选择开始时间和结束时间')
      if (normalizeDateTime(body.startTime) > normalizeDateTime(body.endTime)) throw new Error('结束时间不能早于开始时间')
      body.linkType = body.linkType || 'NONE'
      body.activityId = body.linkType === 'ACTIVITY' ? Number(body.activityId) : null
      body.questionnaireId = body.linkType === 'QUESTIONNAIRE' ? Number(body.questionnaireId) : null
      if (body.linkType === 'ACTIVITY' && !body.activityId) throw new Error('请选择关联活动')
      if (body.linkType === 'QUESTIONNAIRE' && !body.questionnaireId) throw new Error('请选择关联问卷')
    }
    if (props.module === 'activities') {
      body.points = Number(body.points)
      body.participantLimit = Number(body.participantLimit || 0)
      if (!Number.isInteger(body.participantLimit) || body.participantLimit < 0) throw new Error('限制人数必须为0或正整数')
      if (!Number.isInteger(body.points) || body.points <= 0) throw new Error('活动分值必须为正整数')
      if (body.checkinMode !== 'QR' && (!Number.isFinite(Number(body.latitude)) || !Number.isFinite(Number(body.longitude)))) throw new Error('二维码+定位签到活动必须设置有效经纬度')
      if (body.checkinMode !== 'QR' && Number(body.checkinRadiusM) <= 0) throw new Error('签到范围必须大于 0 米')
    }
    if (props.module === 'products') {
      delete body.existingCouponCodes
      if (qrTask.value?.status === 'PROCESSING') throw new Error('二维码正在识别，请等待处理完成')
      body.pointsCost = Number(body.pointsCost)
      body.sortOrder = Number(body.sortOrder ?? 0)
      body.perUserLimit = Number(body.perUserLimit ?? 1)
      body.stock = Number(body.stock || 0)
      if (!Number.isInteger(body.pointsCost) || body.pointsCost < 0) throw new Error('所需积分必须为0或正整数')
      if (!Number.isInteger(body.sortOrder) || body.sortOrder < 0) throw new Error('商品排序必须为非负整数')
      if (!Number.isInteger(body.perUserLimit) || body.perUserLimit < 0) throw new Error('每人限领数量必须为0或正整数')
      if (body.productType !== 'PHYSICAL' && !['DAILY', 'WEEKLY', 'MONTHLY', 'QUARTERLY', 'YEARLY', 'LIFETIME'].includes(body.claimPeriod)) throw new Error('请选择有效的限领周期')
      if (body.publishMode === 'SCHEDULED' && body.status !== 'OFFLINE' && !body.publishAt) throw new Error('请选择定时上线时间')
      if (body.productType !== 'PHYSICAL') {
        body.couponCodes = validateCouponCodesBeforeSave()
        if (dialogMode.value === 'create' && !body.couponCodes.length) throw new Error('请至少添加或导入一个券码')
      }
    }
    if (props.module === 'content' && String(body.contentType || '').startsWith('REWARD_')) {
      body.rewardPoints = Number(body.rewardPoints)
      if (!Number.isInteger(body.rewardPoints) || body.rewardPoints < 1 || body.rewardPoints > 100000) throw new Error('奖励积分请输入1-100000的整数')
      body.content = String(body.rewardPoints)
    }
    if (props.module === 'questionnaires') {
      if (!String(body.startTime || '').trim()) throw new Error('请选择问卷开始时间')
      if (!String(body.endTime || '').trim()) throw new Error('请选择问卷结束时间')
      if (normalizeDateTime(body.startTime) > normalizeDateTime(body.endTime)) throw new Error('问卷结束时间不能早于开始时间')
      body.rewardPoints = Number(body.rewardPoints)
      if (!Number.isInteger(body.rewardPoints) || body.rewardPoints < 1 || body.rewardPoints > 100000) throw new Error('问卷奖励积分请输入1-100000的整数')
      // 仅在提交时清理文本题的隐藏选项，切回选择题时仍可继续编辑原选项。
      if (Array.isArray(body.questions)) {
        body.questions = body.questions.map(({ id, questionType, title, required, options, allowOther }) => ({
          id, questionType, title, required,
          options: questionType === 'TEXT' ? [] : options,
          allowOther: questionType === 'TEXT' ? false : allowOther
        }))
      }
    }
    if (dialogMode.value === 'create') await api.post(`/admin/${props.module}`, body)
    else await api.put(`/admin/${props.module}/${editing.id}`, body)
    if (props.module === 'products') localStorage.removeItem(qrTaskStorageKey(activeQrTaskKey.value))
    dialog.value = false
    ElMessage.success('保存成功')
    load()
  } catch (e: any) { ElMessage.error(e.message) }
}
async function adjust(row: any, type: 'points' | 'stock') {
  try {
    const { value } = await ElMessageBox.prompt(type === 'points' ? '输入积分调整值，负数为扣减' : '输入库存调整值，负数为减少', '调整', { inputPattern: /^-?\d+$/, inputErrorMessage: '请输入整数' })
    await api.post(type === 'points' ? `/admin/users/${row.id}/points` : `/admin/products/${row.id}/stock`, { delta: Number(value), reason: type === 'points' ? '管理员调整' : '库存调整' })
    ElMessage.success('调整成功')
    load()
  } catch (e: any) { if (!['cancel', 'close'].includes(e) && e?.message) ElMessage.error(e.message) }
}
async function showUserDetail(row: any) {
  userDetailLoading.value = true
  userDetailDialog.value = true
  try { userDetail.value = await api.get(`/admin/users/${row.id}`) } catch (e: any) { userDetailDialog.value = false; ElMessage.error(e.message) } finally { userDetailLoading.value = false }
}
async function removeUser(row: any) {
  try {
    await ElMessageBox.confirm(`删除用户“${row.nickname || row.phone || row.id}”后，其报名、问卷、订单和积分记录都会删除，确定继续吗？`, '删除用户', { type: 'warning', confirmButtonText: '确认删除', cancelButtonText: '取消' })
    await api.delete(`/admin/users/${row.id}`)
    ElMessage.success('用户已删除')
    await load()
  } catch (e: any) { if (!['cancel', 'close'].includes(e) && e?.message) ElMessage.error(e.message) }
}
async function orderAction(row: any, action: 'pickup' | 'cancel' | 'cancel-or-revert') {
  try {
    let body = {}
    if (action === 'cancel') {
      const { value } = await ElMessageBox.prompt('请输入取消原因', '取消订单', { inputPattern: /.+/, inputErrorMessage: '必须填写原因' })
      body = { reason: value }
    }
    await api.post(`/admin/orders/${row.id}/${action}`, body)
    ElMessage.success('处理成功')
    load()
  } catch (e: any) { if (!['cancel', 'close'].includes(e) && e?.message) ElMessage.error(e.message) }
}
function isOrderSelectable(row: any) { return row.status === 'PENDING' }
function onOrderSelectionChange(selection: any[]) { selectedOrders.value = selection }
function onUserSelectionChange(selection: any[]) { selection.forEach(row => selectedIds.value.add(Number(row.id))); rows.value.filter(row => !selection.some(item => item.id === row.id)).forEach(row => selectedIds.value.delete(Number(row.id))) }
function onProductSelectionChange(selection: any[]) { selectedProducts.value = selection }
function onTableSelectionChange(selection: any[]) {
  if (props.module === 'orders') onOrderSelectionChange(selection)
  else if (props.module === 'users') onUserSelectionChange(selection)
  else if (props.module === 'products') onProductSelectionChange(selection)
}
function onPageChange(value: number) { page.value = value; load() }
function onPageSizeChange(value: number) { pageSize.value = value; page.value = 1; load() }
function searchOrders() { page.value = 1; load() }
function searchCurrentList() { page.value = 1; load() }
async function loadAllActivityOptions() {
  const statuses = ['DRAFT', 'PUBLISHED', 'OFFLINE']
  const first: any = await api.get('/admin/activities', { params: { statuses, page: 1, pageSize: 100 } })
  const items = [...(first?.items || first || [])]
  const pages = Math.ceil(Number(first?.total || items.length) / 100)
  for (let current = 2; current <= pages; current += 1) {
    const result: any = await api.get('/admin/activities', { params: { statuses, page: current, pageSize: 100 } })
    items.push(...(result?.items || result || []))
  }
  activities.value = items
}
async function loadAllQuestionnaireOptions() {
  const first: any = await api.get('/admin/questionnaires', { params: { page: 1, pageSize: 100 } })
  const items = [...(first?.items || first || [])]
  const pages = Math.ceil(Number(first?.total || items.length) / 100)
  for (let current = 2; current <= pages; current += 1) {
    const result: any = await api.get('/admin/questionnaires', { params: { page: current, pageSize: 100 } })
    items.push(...(result?.items || result || []))
  }
  questionnaires.value = items
}
async function exportUsers(mode: 'range' | 'selected') { const query = mode === 'selected' ? `/api/admin/exports/users/selected?${Array.from(selectedIds.value).map(id => `ids=${id}`).join('&')}` : `/api/admin/exports/users?phone=${encodeURIComponent(search.value)}&createdStart=${encodeURIComponent(userCreatedRange.value[0] || '')}&createdEnd=${encodeURIComponent(userCreatedRange.value[1] || '')}`; const response = await fetch(resolveApiPath(query), { headers: uploadHeaders.value }); if (!response.ok) return ElMessage.error('导出失败'); const url = URL.createObjectURL(await response.blob()); const a = document.createElement('a'); a.href = url; a.download = 'users.xlsx'; a.click(); URL.revokeObjectURL(url) }
async function exportActivity(row: any) { const response = await fetch(resolveApiPath(`/api/admin/activities/${row.id}/participants/export`), { headers: uploadHeaders.value }); if (!response.ok) return ElMessage.error('导出失败'); const url = URL.createObjectURL(await response.blob()); const a = document.createElement('a'); a.href = url; const fileName = String(row.title || '活动参与人').replace(/[\\/:*?"<>|\r\n]/g, '_').trim() || '活动参与人'; a.download = `${fileName}.xlsx`; a.click(); URL.revokeObjectURL(url) }
async function deleteActivity(row: any) {
  try {
    await ElMessageBox.confirm(`删除活动“${row.title || row.id}”后，活动记录及所有用户报名、签到数据将永久删除且不可恢复，确定继续吗？`, '删除活动', { type: 'warning', confirmButtonText: '确认删除', cancelButtonText: '取消' })
    await api.delete(`/admin/activities/${row.id}`)
    ElMessage.success('活动及报名数据已删除')
    await load()
  } catch (e: any) { if (!['cancel', 'close'].includes(e) && e?.message) ElMessage.error(e.message) }
}
async function copyProducts() {
  if (!selectedProducts.value.length) return ElMessage.warning('请先选择商品')
  try {
    const result: any = await api.post('/admin/products/copy', { ids: selectedProducts.value.map(row => row.id) })
    ElMessage.success(`已复制 ${result?.copied ?? selectedProducts.value.length} 个商品`)
    selectedProducts.value = []
    await load()
    ordersTable.value?.clearSelection()
  } catch (e: any) { ElMessage.error(e.message) }
}
async function deleteProduct(row: any) {
  try {
    await ElMessageBox.confirm(`确定删除商品“${row.name}”吗？删除后不可恢复。`, '删除商品', { type: 'warning', confirmButtonText: '确认删除', cancelButtonText: '取消' })
    await api.delete(`/admin/products/${row.id}`)
    ElMessage.success('商品已删除')
    await load()
  } catch (e: any) { if (!['cancel', 'close'].includes(e) && e?.message) ElMessage.error(e.message) }
}
async function deleteSelectedProducts() {
  const ids = selectedProducts.value.map(row => row.id)
  if (!ids.length) return ElMessage.warning('请先选择商品')
  try {
    await ElMessageBox.confirm(`确定删除选中的 ${ids.length} 个商品吗？删除后不可恢复。`, '批量删除商品', { type: 'warning', confirmButtonText: '确认删除', cancelButtonText: '取消' })
    const result: any = await api.post('/admin/products/delete', { ids })
    ElMessage.success(`已删除 ${result?.deleted ?? ids.length} 个商品`)
    selectedProducts.value = []
    await load()
    ordersTable.value?.clearSelection()
  } catch (e: any) { if (!['cancel', 'close'].includes(e) && e?.message) ElMessage.error(e.message) }
}
function selectAllPendingOrders() {
  const pending = rows.value.filter(isOrderSelectable)
  if (!pending.length) return
  ordersTable.value?.clearSelection()
  pending.forEach(row => ordersTable.value?.toggleRowSelection(row, true))
}
async function batchPickupOrders() {
  const ids = selectedOrders.value.filter(isOrderSelectable).map(row => row.id)
  if (!ids.length) return ElMessage.warning('请先勾选待核销订单')
  if (ids.length > 500) return ElMessage.warning('一次最多批量核销500个订单，请分批操作')
  try {
    await ElMessageBox.confirm(`已选择 ${ids.length} 个订单，确认批量核销吗？`, '批量核销', { type: 'warning', confirmButtonText: '确认核销', cancelButtonText: '取消' })
    const result: any = await api.post('/admin/orders/pickup/batch', { ids })
    ElMessage.success(`已核销 ${result?.pickedUp ?? ids.length} 个订单`)
    await load()
  } catch (e: any) { if (!['cancel', 'close'].includes(e) && e?.message) ElMessage.error(e.message) }
}
async function batchCancelOrders() {
  const ids = selectedOrders.value.filter(isOrderSelectable).map(row => row.id)
  if (!ids.length) return ElMessage.warning('请先勾选待取消订单')
  if (ids.length > 500) return ElMessage.warning('一次最多批量取消500个订单，请分批操作')
  try {
    const { value: reason } = await ElMessageBox.prompt(`已选择 ${ids.length} 个订单，请填写所有订单共用的取消原因`, '批量取消', {
      inputValidator: value => {
        if (!value?.trim()) return '必须填写取消原因'
        if (Array.from(value).length > 300) return '取消原因不能超过300个字符'
        return true
      },
      inputErrorMessage: '取消原因必填，且不能超过300个字符',
      confirmButtonText: '确认取消',
      cancelButtonText: '返回'
    })
    const result: any = await api.post('/admin/orders/cancel/batch', { ids, reason })
    ElMessage.success(`已取消 ${result?.cancelled ?? ids.length} 个订单，积分已按规则退还`)
    await load()
  } catch (e: any) { if (!['cancel', 'close'].includes(e) && e?.message) ElMessage.error(e.message) }
}
async function showQr(row: any) {
  try {
    resetEditing()
    Object.assign(editing, row)
    const data: any = await api.get(`/admin/activities/${row.id}/qr`)
    const response = await fetch(resolveApiPath(`/api/admin/activities/${row.id}/qr.png`), { headers: uploadHeaders.value })
    if (!response.ok) throw new Error('二维码加载失败')
    if (qrImageUrl.value) URL.revokeObjectURL(qrImageUrl.value)
    qr.value = data.token
    qrImageUrl.value = URL.createObjectURL(await response.blob())
    dialogMode.value = 'qr'
    dialog.value = true
  } catch (e: any) { ElMessage.error(e.message) }
}
async function showActivityQr(row: any) {
  try {
    resetEditing()
    Object.assign(editing, row)
    const data: any = await api.get(`/admin/activities/${row.id}/share-link`)
    const response = await fetch(resolveApiPath(`/api/admin/activities/${row.id}/share-qr.png`), { headers: uploadHeaders.value })
    if (!response.ok) throw new Error('活动二维码加载失败')
    if (qrImageUrl.value) URL.revokeObjectURL(qrImageUrl.value)
    qr.value = data.url
    qrImageUrl.value = URL.createObjectURL(await response.blob())
    dialogMode.value = 'activityQr'
    dialog.value = true
  } catch (e: any) { ElMessage.error(e.message) }
}
async function saveActivityQrImage() {
  const type = dialogMode.value === 'qr' ? '核销码' : '活动码'
  const path = dialogMode.value === 'qr' ? `/api/admin/activities/${editing.id}/qr.png` : `/api/admin/activities/${editing.id}/share-qr.png`
  const name = String(editing.title || '活动').replace(/[\\/:*?"<>|\r\n]/g, '_').trim() || '活动'
  try {
    const response = await fetch(resolveApiPath(path), { headers: uploadHeaders.value })
    if (!response.ok) throw new Error('二维码加载失败')
    const url = URL.createObjectURL(await response.blob())
    const link = document.createElement('a')
    link.href = url
    link.download = `${name}-${type}.png`
    link.click()
    URL.revokeObjectURL(url)
  } catch (e: any) { ElMessage.error(e.message || '保存失败') }
}
function closeDialog() {
  stopQrTaskPolling()
  if (props.module === 'products' && dialogMode.value === 'create' && activeQrTaskKey.value) {
    localStorage.removeItem(qrTaskStorageKey(activeQrTaskKey.value))
    qrTask.value = null
    activeQrTaskKey.value = ''
  }
  if (qrImageUrl.value) URL.revokeObjectURL(qrImageUrl.value)
  qrImageUrl.value = ''
}
function showResults(row: any) { resultsQuestionnaire.value = row; resultsDialog.value = true }
async function exportData() {
  const resource = props.module === 'activities' ? 'participants' : props.module === 'questionnaires' ? 'responses' : 'points'
  const response = await fetch(resolveApiPath(`/api/admin/exports/${resource}`), { headers: uploadHeaders.value })
  if (!response.ok) return ElMessage.error('导出失败')
  const blob = await response.blob(), url = URL.createObjectURL(blob), a = document.createElement('a')
  a.href = url; a.download = `${resource}.xlsx`; a.click(); URL.revokeObjectURL(url)
}
async function exportQuestionnaire(row: any) {
  try {
    const response = await fetch(resolveApiPath(`/api/admin/exports/questionnaires/${row.id}`), { headers: uploadHeaders.value })
    if (!response.ok) {
      let message = '导出失败'
      try { message = (await response.json()).message || message } catch {}
      throw new Error(message)
    }
    const blob = await response.blob()
    const url = URL.createObjectURL(blob)
    const link = document.createElement('a')
    link.href = url
    link.download = `questionnaire-${row.id}-statistics.xlsx`
    link.click()
    URL.revokeObjectURL(url)
  } catch (e: any) { ElMessage.error(e.message || '导出失败') }
}
async function downloadFile(path: string, filename: string) { const response = await fetch(resolveApiPath(path), { headers: uploadHeaders.value }); if (!response.ok) throw new Error('下载失败'); const url = URL.createObjectURL(await response.blob()); const link = document.createElement('a'); link.href = url; link.download = filename; link.click(); URL.revokeObjectURL(url) }
async function downloadQuestionnaireQr(row: any) { try { await downloadFile(`/api/admin/questionnaires/${row.id}/share-qr.png`, `${String(row.name || '问卷').replace(/[\\/:*?"<>|]/g, '_')}-二维码.png`) } catch (e: any) { ElMessage.error(e.message) } }
function chooseImport(kind: 'coupon' | 'questions') { importKind.value = kind; if (importInput.value) { importInput.value.value = ''; importInput.value.click() } }
async function onImportFile(event: Event) {
  const file = (event.target as HTMLInputElement).files?.[0]
  if (!file) return
  const form = new FormData(); form.append('file', file)
  if (importKind.value === 'coupon') form.append('productType', editing.productType || '')
  try {
    const path = importKind.value === 'coupon' ? '/api/admin/products/coupon-codes/parse' : '/api/admin/questionnaires/questions/import'
    const response = await fetch(resolveApiPath(path), { method: 'POST', headers: uploadHeaders.value, body: form })
    const payload = await response.json()
    if (!response.ok || payload.code !== 'OK') throw new Error(payload.message || '导入失败')
    if (importKind.value === 'coupon') { editing.couponCodes = [...(editing.couponCodes || []), ...(payload.data?.codes || [])]; ElMessage.success(`已读取 ${payload.data?.codes?.length || 0} 个券码，保存商品后生效`) }
    else { const imported = payload.data?.questions || []; await ElMessageBox.confirm(`导入文件包含 ${imported.length} 道题，${editing.hasResponses ? '确认追加为新题目吗？' : '确认替换当前题目吗？'}`, '导入问卷题目', { type: 'warning', confirmButtonText: editing.hasResponses ? '确认追加' : '确认替换', cancelButtonText: '取消' }); const importedQuestions = imported.map((question: any) => ({ ...question, options: question.allowOther && !question.options.includes('其他') ? [...question.options, '其他'] : question.options, existingOptionCount: 0 })); editing.questions = editing.hasResponses ? [...(editing.questions || []), ...importedQuestions] : importedQuestions; ElMessage.success(editing.hasResponses ? '题目已追加' : '题目已导入') }
  } catch (e: any) { if (!['cancel', 'close'].includes(e) && e?.message) ElMessage.error(e.message) }
}
function addCouponCode() { (editing.couponCodes || (editing.couponCodes = [])).push('') }
function removeCouponCode(index: number) { editing.couponCodes.splice(index, 1) }
function validateCouponCodesBeforeSave() {
  const pending = Array.isArray(editing.couponCodes) ? editing.couponCodes : []
  const existing = new Set((editing.existingCouponCodes || []).map((row: any) => String(row.code_value || '').trim().toLowerCase()).filter(Boolean))
  const seen = new Set<string>()
  const normalized: string[] = []
  pending.forEach((raw: unknown, index: number) => {
    const code = String(raw ?? '').trim()
    if (!code) throw new Error(`第${index + 1}条券码不能为空`)
    if (code.length > 500) throw new Error(`第${index + 1}条券码超过500个字符`)
    const key = code.toLowerCase()
    if (seen.has(key)) throw new Error(`第${index + 1}条券码重复：${code}`)
    if (existing.has(key)) throw new Error(`券码已存在：${code}`)
    seen.add(key)
    normalized.push(code)
  })
  editing.couponCodes = normalized
  return normalized
}
async function deleteCouponCode(row: any) {
  if (row.status === 'ASSIGNED') return ElMessage.warning('已领取券码不可删除')
  try {
    await ElMessageBox.confirm('删除后该券码将无法恢复，确定删除吗？', '删除券码', { type: 'warning', confirmButtonText: '确认删除', cancelButtonText: '取消' })
    await api.delete(`/admin/products/${editing.id}/coupon-codes/${row.id}`)
    editing.existingCouponCodes = (editing.existingCouponCodes || []).filter((item: any) => item.id !== row.id)
    ElMessage.success('券码已删除')
    await load()
  } catch (e: any) { if (!['cancel', 'close'].includes(e) && e?.message) ElMessage.error(e.message) }
}
function qrTaskStorageKey(key: string) { return `product-qr-task:${getAdminStorage('adminName') || 'admin'}:${key}` }
function stopQrTaskPolling() {
  if (qrTaskTimer !== null) window.clearTimeout(qrTaskTimer)
  qrTaskTimer = null
  qrTaskLoading.value = false
}
function resumeQrTask(key: string) {
  const stored = localStorage.getItem(qrTaskStorageKey(key))
  qrTask.value = null
  if (!stored) return
  const taskId = Number(stored)
  if (!Number.isSafeInteger(taskId) || taskId <= 0) return
  qrTask.value = { taskId, status: 'PROCESSING', items: [] }
  pollQrTask(taskId, key)
}
function chooseQrImages() { qrImageInput.value?.click() }
async function onQrImagesSelected(event: Event) {
  const input = event.target as HTMLInputElement
  const files = Array.from(input.files || [])
  input.value = ''
  if (!files.length) return
  if (files.length > 100) return ElMessage.error('一次最多上传100张二维码图片')
  const invalid = files.find(file => !/^image\/(png|jpeg)$/.test(file.type) && !/\.(png|jpe?g)$/i.test(file.name))
  if (invalid) return ElMessage.error(`${invalid.name} 不是PNG或JPG图片`)
  const tooLarge = files.find(file => file.size > 10 * 1024 * 1024)
  if (tooLarge) return ElMessage.error(`${tooLarge.name} 超过10MB`)

  stopQrTaskPolling()
  qrTaskLoading.value = true
  qrTask.value = { status: 'PROCESSING', total_count: files.length, success_count: 0, failed_count: 0, items: files.map(file => ({ original_name: file.name, status: 'PROCESSING' })) }
  try {
    const form = new FormData()
    files.forEach(file => form.append('files', file))
    if (dialogMode.value === 'edit') form.append('productId', String(editing.id))
    const response = await fetch(resolveApiPath('/api/admin/products/coupon-qr/tasks'), { method: 'POST', headers: uploadHeaders.value, body: form })
    const payload = await response.json()
    if (!response.ok || !payload.success || !payload.data?.taskId) throw new Error(payload.message || '二维码任务创建失败')
    const taskId = Number(payload.data.taskId)
    const key = activeQrTaskKey.value
    localStorage.setItem(qrTaskStorageKey(key), String(taskId))
    qrTask.value = { ...qrTask.value, ...payload.data, taskId }
    pollQrTask(taskId, key)
  } catch (e: any) {
    qrTaskLoading.value = false
    qrTask.value = { ...qrTask.value, status: 'FAILED', failed_count: files.length, items: files.map(file => ({ original_name: file.name, status: 'FAILED', error_message: e.message || '任务创建失败' })) }
    ElMessage.error(e.message || '二维码任务创建失败')
  }
}
async function pollQrTask(taskId: number, key: string) {
  stopQrTaskPolling()
  qrTaskLoading.value = true
  const poll = async () => {
    try {
      const result: any = await api.get(`/admin/products/coupon-qr/tasks/${taskId}`)
      qrTask.value = result
      if (result.done || result.status !== 'PROCESSING') {
        qrTaskLoading.value = false
        if (key === 'new' && result.items) {
          const codes = result.items.filter((item: any) => item.status === 'SUCCESS').map((item: any) => item.code_value).filter(Boolean)
          editing.couponCodes = [...(editing.couponCodes || []), ...codes]
        } else if (key !== 'new') {
          editing.existingCouponCodes = await api.get(`/admin/products/${key}/coupon-codes`)
        }
        return
      }
      if (dialog.value) qrTaskTimer = window.setTimeout(poll, 1200)
      else qrTaskLoading.value = false
    } catch (e: any) {
      qrTaskLoading.value = false
      if (dialog.value) ElMessage.error(e.message || '读取二维码任务失败')
    }
  }
  await poll()
}
async function openReviews(row: any) { if (!row.review_required) return; reviewActivity.value = row; reviewName.value = ''; reviewSchool.value = ''; reviewSelected.value = []; reviewDialog.value = true; await loadReviews() }
async function loadReviews() { if (!reviewActivity.value) return; reviewLoading.value = true; try { reviewRows.value = await api.get(`/admin/activities/${reviewActivity.value.id}/reviews`, { params: { name: reviewName.value, school: reviewSchool.value } }) } catch (e: any) { ElMessage.error(e.message) } finally { reviewLoading.value = false } }
async function reviewBatch(action: 'APPROVE' | 'REJECT', selected = reviewSelected.value) {
  const ids = selected.map(row => row.id)
  if (!ids.length) return ElMessage.warning('请选择报名用户')
  let rejectReason = ''
  try {
    await ElMessageBox.confirm(`确认${action === 'APPROVE' ? '通过' : '拒绝'} ${ids.length} 名用户的报名吗？`, '活动报名审核', { type: action === 'REJECT' ? 'warning' : 'info' })
    if (action === 'REJECT') {
      try {
        await ElMessageBox.confirm('是否填写拒绝原因？填写后用户可在活动详情中查看。', '拒绝原因', { confirmButtonText: '填写原因', cancelButtonText: '不填写', distinguishCancelAndClose: true })
        const result = await ElMessageBox.prompt('请输入拒绝原因', '拒绝原因', { inputType: 'textarea', inputPlaceholder: '选填，最多1000字', inputValidator: value => !value || value.length <= 1000 || '最多1000字', confirmButtonText: '保存原因', cancelButtonText: '不填写' })
        rejectReason = String(result.value || '').trim()
      } catch (reasonAction: any) {
        if (reasonAction === 'close') return
      }
    }
    await api.post(`/admin/activities/${reviewActivity.value.id}/reviews/batch`, { ids, action, rejectReason })
    ElMessage.success('审核成功')
    await loadReviews(); await load()
  } catch (e: any) { if (!['cancel', 'close'].includes(e) && e?.message) ElMessage.error(e.message) }
}
function openReviewNote(row: any) { reviewNoteRow.value = row; reviewNoteText.value = row.review_note || ''; reviewNoteDialog.value = true }
function reviewNotePreview(value: unknown) { const text = String(value || ''); const chars = Array.from(text); return `${chars.length > 10 ? `${chars.slice(0, 10).join('')}...` : text} ` }
async function saveReviewNote() { if (!reviewNoteRow.value) return; try { await api.put(`/admin/activities/${reviewActivity.value.id}/reviews/${reviewNoteRow.value.id}/note`, { note: reviewNoteText.value }); reviewNoteDialog.value = false; ElMessage.success('备注已保存'); await loadReviews() } catch (e: any) { ElMessage.error(e.message) } }
async function deleteReviewNote() { if (!reviewNoteRow.value) return; try { await ElMessageBox.confirm('删除后该备注将无法恢复，确定删除吗？', '删除备注', { type: 'warning' }); await api.delete(`/admin/activities/${reviewActivity.value.id}/reviews/${reviewNoteRow.value.id}/note`); reviewNoteDialog.value = false; ElMessage.success('备注已删除'); await loadReviews() } catch (e: any) { if (!['cancel', 'close'].includes(e) && e?.message) ElMessage.error(e.message) } }
function addQuestion() { (editing.questions || (editing.questions = [])).push({ questionType: 'SINGLE', title: '', options: ['选项一', '选项二'], required: true, allowOther: false, existingOptionCount: 0 }) }
function removeQuestion(i: number) { editing.questions.splice(i, 1) }
function addOption(question: any) { (question.options || (question.options = [])).push('新选项') }
function removeOption(question: any, index: number) { if (index >= Number(question.existingOptionCount || 0)) question.options.splice(index, 1) }
function setAllowOther(question: any, enabled: boolean) { question.allowOther = enabled; if (enabled && !question.options.includes('其他')) question.options.push('其他'); if (!enabled) question.options = question.options.filter((option: string) => option !== '其他') }
function uploadSuccess(result: any) {
  const url = result.data?.url || result.url
  if (props.module === 'questionnaires') editing.popupImageUrl = url
  else if (['content', 'banners'].includes(props.module)) editing.imageUrl = url
  else editing.coverUrl = url
}

async function uploadImage(options: UploadRequestOptions) {
  try {
    const result = await uploadAdminImage(options.file)
    options.onSuccess?.(result)
    return result
  } catch (error: any) {
    options.onError?.(error)
    throw error
  }
}

function imageUploadError(error: any) {
  ElMessage.error(error.message || '图片上传失败')
}
async function removeBanner(row: any) {
  try {
    await ElMessageBox.confirm('删除后该 banner 将不再展示，确定删除吗？', '删除 banner', { type: 'warning', confirmButtonText: '删除', cancelButtonText: '取消' })
    await api.delete(`/admin/banners/${row.id}`)
    ElMessage.success('删除成功')
    await load()
  } catch (e: any) { if (!['cancel', 'close'].includes(e) && e?.message) ElMessage.error(e.message) }
}
watch(() => props.module, (module, previousModule) => {
  if (previousModule === 'dashboard' && module !== 'dashboard') {
    disposeDashboardChart()
    dashboardTrend.value = null
  }
  load()
})
watch(dashboardDimension, () => { if (props.module === 'dashboard') loadDashboardTrend() })
onMounted(load)
onMounted(() => window.addEventListener('resize', resizeDashboardChart))
onBeforeUnmount(() => { closeDialog(); window.removeEventListener('resize', resizeDashboardChart); disposeDashboardChart() })
</script>

<template>
  <input ref="importInput" type="file" accept=".xlsx" hidden @change="onImportFile" />
  <input ref="qrImageInput" type="file" accept="image/png,image/jpeg,.png,.jpg,.jpeg" multiple hidden @change="onQrImagesSelected" />
  <el-container class="admin">
    <el-aside width="238px">
      <div class="logo"><span>π</span><div><b>鄞领π</b><small>运营管理平台</small></div></div>
      <el-menu :default-active="module" @select="go"><el-menu-item v-for="m in visibleMenus" :key="m[0]" :index="m[0]">{{ m[1] }}</el-menu-item></el-menu>
      <div class="operator"><span>{{ session.username }}</span><div><el-button link @click="passwordDialog = true">修改密码</el-button><el-button link @click="session.logout">退出</el-button></div></div>
    </el-aside>
    <el-container>
      <el-header><span>工作台 / <b>{{ title }}</b></span><span>{{ new Date().toLocaleDateString() }}</span></el-header>
      <el-main v-loading="loading">
        <div class="heading"><div><h1>{{ title }}</h1><p>鄞领π业务数据与运营操作</p></div><div class="toolbar">
          <el-input v-if="['users','products'].includes(module)" v-model="search" :placeholder="module === 'users' ? '手机号模糊查询' : '商品名称模糊查询'" clearable @keyup.enter="searchCurrentList" @clear="searchCurrentList" />
          <el-date-picker v-if="module === 'users'" v-model="userCreatedRange" type="daterange" value-format="YYYY-MM-DD" start-placeholder="注册开始" end-placeholder="注册结束" @change="searchCurrentList" />
          <el-button v-if="module === 'users'" @click="exportUsers('range')">导出新增用户</el-button><el-button v-if="module === 'users'" type="primary" :disabled="!selectedIds.size" @click="exportUsers('selected')">导出已选</el-button>
          <el-input v-if="module === 'orders'" v-model="ordersPhone" placeholder="按手机号搜索" clearable @keyup.enter="searchOrders" @clear="searchOrders" /><el-input v-if="module === 'orders'" v-model="ordersProductName" placeholder="按商品名称搜索" clearable @keyup.enter="searchOrders" @clear="searchOrders" />
          <el-button v-if="module === 'orders'" @click="searchOrders">查询</el-button>
          <el-button v-if="module === 'orders'" :disabled="!rows.some(isOrderSelectable)" @click="selectAllPendingOrders">全选待核销</el-button>
          <el-button v-if="module === 'orders'" type="primary" :disabled="!selectedOrders.length" @click="batchPickupOrders">批量核销{{ selectedOrders.length ? `（${selectedOrders.length}）` : '' }}</el-button>
          <el-button v-if="module === 'orders'" type="danger" plain :disabled="!selectedOrders.length" @click="batchCancelOrders">批量取消{{ selectedOrders.length ? `（${selectedOrders.length}）` : '' }}</el-button>
          <el-select v-if="module === 'activities'" v-model="activityStatuses" multiple collapse-tags placeholder="活动状态" style="width:180px" @change="searchCurrentList"><el-option label="草稿" value="DRAFT" /><el-option label="已发布" value="PUBLISHED" /><el-option label="已下架" value="OFFLINE" /></el-select>
          <el-button v-if="module === 'products'" type="primary" :disabled="!selectedProducts.length" @click="copyProducts">复制所选</el-button>
          <el-button v-if="module === 'products'" type="danger" plain :disabled="!selectedProducts.length" @click="deleteSelectedProducts">删除所选</el-button>
          <el-button v-if="['activities','questionnaires','products','banners'].includes(module)" type="primary" @click="create">新增</el-button>
        </div></div>
        <div v-if="module === 'dashboard'" class="stats">
          <el-card><small>注册用户</small><strong>{{ dashboard.users || 0 }}</strong></el-card><el-card><small>活动数量</small><strong>{{ dashboard.activities || 0 }}</strong></el-card>
          <el-card><small>兑换订单</small><strong>{{ dashboard.orders || 0 }}</strong></el-card><el-card><small>累计发放积分</small><strong>{{ dashboard.pointsIssued || 0 }}</strong></el-card>
        </div>
        <el-card v-if="module === 'dashboard'" class="dashboard-trend" shadow="never">
          <div class="dashboard-trend__head"><div><h2>运营趋势</h2><p>按时间维度查看用户与活动数据</p></div><el-radio-group v-model="dashboardDimension" size="small"><el-radio-button label="year">年</el-radio-button><el-radio-button label="month">月</el-radio-button><el-radio-button label="day">日</el-radio-button></el-radio-group></div>
          <div ref="dashboardChartEl" class="dashboard-chart" v-loading="!dashboardTrend" />
        </el-card>
        <el-card v-else shadow="never"><el-table ref="ordersTable" :data="rows" :class="{ 'single-line-table-header': ['activities','questionnaires'].includes(module) }" row-key="id" empty-text="暂无数据" @selection-change="onTableSelectionChange">
          <el-table-column v-if="['orders','users','products'].includes(module)" type="selection" width="48" :selectable="module === 'orders' ? isOrderSelectable : undefined" reserve-selection />
          <el-table-column v-for="c in columns" :key="c" :prop="c" :label="columnLabel(c)" :width="tableColumnWidth(c)" :min-width="tableColumnWidth(c) || (c === 'image_url' ? 150 : 130)" show-overflow-tooltip><template #default="{ row, $index }">
            <el-image v-if="module === 'banners' && c === 'image_url' && row[c]" :src="row[c]" fit="cover" style="width: 120px; height: 54px; border-radius: 6px" :preview-src-list="[row[c]]" preview-teleported />
            <span v-else-if="module === 'activities' && c === 'id'">{{ (page - 1) * pageSize + $index + 1 }}</span>
            <span v-else>{{ displayValue(c, row[c]) }}</span>
          </template></el-table-column>
          <el-table-column label="操作" :fixed="['activities','questionnaires'].includes(module) ? false : 'right'" header-align="center" :width="['activities','questionnaires'].includes(module) ? undefined : module === 'banners' ? 180 : 260" :min-width="module === 'questionnaires' ? 300 : module === 'activities' ? 320 : undefined" :class-name="module === 'activities' ? 'activity-actions-column' : module === 'questionnaires' ? 'questionnaire-actions-column' : ''"><template #default="{ row }">
            <el-button v-if="['activities','questionnaires','products','content','banners'].includes(module)" link type="primary" @click="edit(row)">{{ module === 'banners' ? '修改' : '编辑' }}</el-button>
            <el-button v-if="module === 'banners'" link type="danger" @click="removeBanner(row)">删除</el-button>
            <el-button v-if="module === 'questionnaires'" link type="success" @click="showResults(row)">统计结果</el-button>
            <el-button v-if="module === 'questionnaires'" link type="success" @click="exportQuestionnaire(row)">导出统计</el-button>
            <el-button v-if="module === 'questionnaires'" link type="primary" @click="downloadQuestionnaireQr(row)">二维码下载</el-button>
            <el-button v-if="module === 'users'" link type="primary" @click="adjust(row,'points')">调整积分</el-button>
            <el-button v-if="module === 'users'" link type="primary" @click="showUserDetail(row)">详情</el-button>
            <el-button v-if="module === 'users'" link type="danger" @click="removeUser(row)">删除</el-button>
            <el-button v-if="module === 'products'" link type="primary" :disabled="row.product_type !== 'PHYSICAL'" @click="adjust(row,'stock')">调整库存</el-button>
            <el-button v-if="module === 'products'" link type="danger" @click="deleteProduct(row)">删除</el-button>
            <el-button v-if="module === 'activities' && ['QR','BOTH'].includes(row.checkin_mode || 'QR')" link @click="showQr(row)">核销码</el-button>
            <el-button v-if="module === 'activities'" link type="primary" @click="showActivityQr(row)">活动码</el-button>
            <el-button v-if="module === 'activities'" link type="success" @click="exportActivity(row)">导出</el-button>
            <el-button v-if="module === 'activities'" link type="warning" :disabled="!row.review_required" @click="openReviews(row)">审核</el-button>
            <el-button v-if="module === 'activities'" link type="danger" @click="deleteActivity(row)">删除</el-button>
            <el-button v-if="module === 'orders' && row.status === 'PENDING'" link type="success" @click="orderAction(row,'pickup')">确认核销</el-button>
            <el-button v-if="module === 'orders' && row.status === 'PENDING'" link type="danger" @click="orderAction(row,'cancel')">取消</el-button>
            <el-button v-if="module === 'orders' && row.status === 'PICKED_UP' && (!row.product_type || row.product_type === 'PHYSICAL')" link type="warning" @click="orderAction(row,'cancel-or-revert')">撤销核销</el-button>
          </template></el-table-column>
        </el-table><el-pagination v-if="['users','orders','points','activities','questionnaires','products'].includes(module)" layout="total, sizes, prev, pager, next" :total="total" :current-page="page" :page-size="pageSize" :page-sizes="[10,20,50,100]" @current-change="onPageChange" @size-change="onPageSizeChange" /></el-card>
      </el-main>
    </el-container>
  </el-container>

  <el-dialog v-model="dialog" class="workbench-dialog" destroy-on-close :title="dialogMode === 'qr' ? '活动签到二维码' : dialogMode === 'activityQr' ? '活动二维码' : (dialogMode === 'create' ? '新增' : '编辑') + title" :width="!['qr','activityQr'].includes(dialogMode) && ['activities','products'].includes(module) ? '900px' : '680px'" @closed="closeDialog">
    <div v-if="['qr','activityQr'].includes(dialogMode)" class="qr-panel"><div class="qr-image-wrap"><img :src="qrImageUrl" /></div><el-button type="primary" @click="saveActivityQrImage">保存图片</el-button><code>{{ qr }}</code><p>{{ dialogMode === 'qr' ? '该二维码长期有效，仅用于当前活动现场签到。' : '扫码打开活动详情；支持微信及其他可扫描二维码的 App。' }}</p></div>
    <el-form v-else ref="editFormRef" :model="editing" :rules="module === 'products' ? productFormRules : module === 'questionnaires' ? questionnaireFormRules : undefined" label-width="110px">
      <template v-if="module === 'activities'">
        <el-form-item label="标题"><el-input v-model="editing.title" /></el-form-item>
        <el-form-item label="活动分值"><el-input-number v-model="editing.points" :min="1" :precision="0" /></el-form-item>
        <el-form-item label="限制人数"><el-input-number v-model="editing.participantLimit" :min="0" :precision="0" /><span class="unit">0表示不限制</span></el-form-item>
        <el-form-item label="封面"><el-input v-model="editing.coverUrl" /><el-upload class="inline-upload" action="/api/admin/uploads" :headers="uploadHeaders" :show-file-list="false" :disabled="uploading" :http-request="uploadImage" :on-success="uploadSuccess" :on-error="imageUploadError"><el-button :loading="uploading" :disabled="uploading">上传图片</el-button></el-upload><span class="upload-size-tip">建议尺寸：1380 × 560 px（约 2.5:1）；主体留出安全边距</span></el-form-item>
        <el-form-item label="报名开始"><el-date-picker v-model="editing.signupStart" class="date-time-picker" type="datetime" format="YYYY-MM-DD HH:mm:ss" value-format="YYYY-MM-DD HH:mm:ss" placeholder="选择报名开始时间" /></el-form-item>
        <el-form-item label="报名结束"><el-date-picker v-model="editing.signupEnd" class="date-time-picker" type="datetime" format="YYYY-MM-DD HH:mm:ss" value-format="YYYY-MM-DD HH:mm:ss" placeholder="选择报名结束时间" /></el-form-item>
        <el-form-item label="活动开始"><el-date-picker v-model="editing.startTime" class="date-time-picker" type="datetime" format="YYYY-MM-DD HH:mm:ss" value-format="YYYY-MM-DD HH:mm:ss" placeholder="选择活动开始时间" /></el-form-item>
        <el-form-item label="活动结束"><el-date-picker v-model="editing.endTime" class="date-time-picker" type="datetime" format="YYYY-MM-DD HH:mm:ss" value-format="YYYY-MM-DD HH:mm:ss" placeholder="选择活动结束时间" /></el-form-item>
        <el-form-item label="地点"><el-input v-model="editing.placeName" /></el-form-item><el-form-item label="地址"><el-input v-model="editing.address" /></el-form-item>
        <el-form-item label="签到方式"><el-select v-model="editing.checkinMode" class="full-control"><el-option label="二维码签到" value="QR" /><el-option label="二维码+定位签到" value="BOTH" /></el-select></el-form-item>
        <el-form-item label="报名审核"><el-switch v-model="editing.reviewRequired" active-text="需要审核" inactive-text="无需审核" /></el-form-item>
        <template v-if="editing.checkinMode !== 'QR'">
          <el-form-item label="签到位置"><AmapLocationPicker v-model:longitude="editing.longitude" v-model:latitude="editing.latitude" :address="editing.address" /></el-form-item>
          <el-form-item label="签到范围"><el-input-number v-model="editing.checkinRadiusM" :min="1" :precision="0" /><span class="unit">米</span></el-form-item>
        </template>
        <el-form-item label="状态"><el-select v-model="editing.status"><el-option label="草稿" value="DRAFT" /><el-option label="已发布" value="PUBLISHED" /><el-option label="已下架" value="OFFLINE" /></el-select></el-form-item>
        <el-form-item label="详情"><RichTextEditor v-model="editing.description" upload-purpose="activity-detail" /></el-form-item>
      </template>
      <template v-else-if="module === 'questionnaires'">
        <el-form-item label="名称"><el-input v-model="editing.name" /></el-form-item>
        <el-form-item label="弹框图片"><el-input v-model="editing.popupImageUrl" placeholder="上传后自动填写图片地址" /><el-upload class="inline-upload" action="/api/admin/uploads" :headers="uploadHeaders" :show-file-list="false" accept="image/*" :disabled="uploading" :http-request="uploadImage" :on-success="uploadSuccess" :on-error="imageUploadError"><el-button :loading="uploading" :disabled="uploading">上传图片</el-button></el-upload><el-image v-if="editing.popupImageUrl" :src="editing.popupImageUrl" fit="contain" style="width: 160px; height: 100px; margin-left: 12px" /><span class="upload-size-tip">建议尺寸：600 × 600 px（接近方形，主体居中）</span></el-form-item>
        <el-form-item label="弹框标题"><el-input v-model="editing.popupTitle" placeholder="默认：填写调查问卷" maxlength="200" /></el-form-item>
        <el-form-item label="问卷头部"><el-input v-model="editing.headerTitle" placeholder="默认：问卷任务" maxlength="200" /></el-form-item>
        <el-form-item label="奖励积分"><el-input-number v-model="editing.rewardPoints" :min="1" :max="100000" :precision="0" /><span class="unit">积分</span></el-form-item>
        <el-form-item label="置顶问卷"><el-switch v-model="editing.pinned" active-text="置顶" inactive-text="普通" /></el-form-item>
        <el-form-item label="开始时间"><el-date-picker v-model="editing.startTime" class="date-time-picker" type="datetime" format="YYYY-MM-DD HH:mm:ss" value-format="YYYY-MM-DD HH:mm:ss" placeholder="选择开始时间" /></el-form-item>
        <el-form-item label="结束时间"><el-date-picker v-model="editing.endTime" class="date-time-picker" type="datetime" format="YYYY-MM-DD HH:mm:ss" value-format="YYYY-MM-DD HH:mm:ss" placeholder="选择结束时间" /></el-form-item>
        <el-form-item label="状态"><el-select v-model="editing.status"><el-option label="草稿" value="DRAFT" /><el-option label="已发布" value="PUBLISHED" /><el-option label="已结束" value="ENDED" /></el-select></el-form-item>
        <el-form-item label="说明"><el-input v-model="editing.description" type="textarea" /></el-form-item>
        <el-form-item label="题目"><div class="question-editor"><div class="question-import-actions"><el-button @click="chooseImport('questions')">导入 Excel</el-button><el-button link type="primary" @click="downloadFile('/api/admin/questionnaires/questions/template', '问卷题目导入模板.xlsx')">下载模板</el-button><span class="field-tip">导入模板“允许其他”列填写“是”即可启用其他选项。</span><span v-if="editing.hasResponses" class="field-tip">已有答卷：原题不可修改，可删除或追加新选项</span></div><div v-for="(q, i) in editing.questions" :key="q.id || i" class="question-row">
          <div class="question-head"><el-select v-model="q.questionType" :disabled="!!q.id && editing.hasResponses"><el-option label="单选" value="SINGLE" /><el-option label="多选" value="MULTIPLE" /><el-option label="文本" value="TEXT" /></el-select><el-input v-model="q.title" placeholder="题目标题" :disabled="!!q.id && editing.hasResponses" /><el-switch v-model="q.required" active-text="必填" :disabled="!!q.id && editing.hasResponses" /><el-button link type="danger" @click="removeQuestion(i)">删除</el-button></div>
          <div v-if="q.questionType !== 'TEXT'" class="option-list"><div v-for="(_, oi) in q.options" :key="oi" class="option-edit-row"><el-input v-model="q.options[oi]" :disabled="(q.allowOther && q.options[oi] === '其他') || (!!q.id && editing.hasResponses && oi < Number(q.existingOptionCount || 0))" /><el-button v-if="oi >= Number(q.existingOptionCount || 0) && !(q.allowOther && q.options[oi] === '其他')" link type="danger" @click="removeOption(q, oi)">删除</el-button></div><el-button link @click="addOption(q)">+ 选项</el-button><el-switch :model-value="q.allowOther" active-text="允许其他" :disabled="!!q.id && editing.hasResponses" @change="setAllowOther(q, !!$event)" /></div>
        </div><el-button @click="addQuestion">+ 添加题目</el-button></div></el-form-item>
      </template>
      <template v-else-if="module === 'products'">
        <el-form-item label="商品类型"><el-tag>{{ displayValue('product_type', editing.productType) }}</el-tag></el-form-item>
        <el-form-item label="名称" prop="name"><el-input v-model="editing.name" /></el-form-item><el-form-item label="图片" prop="coverUrl"><el-input v-model="editing.coverUrl" /><el-upload class="inline-upload" action="/api/admin/uploads" :headers="uploadHeaders" :show-file-list="false" :disabled="uploading" :http-request="uploadImage" :on-success="uploadSuccess" :on-error="imageUploadError"><el-button :loading="uploading" :disabled="uploading">上传图片</el-button></el-upload><span class="upload-size-tip">建议尺寸：600 × 600 px（接近方形，主体居中）</span></el-form-item>
        <el-form-item label="所需积分"><el-input-number v-model="editing.pointsCost" :min="0" :precision="0" /></el-form-item><el-form-item label="排序"><el-input-number v-model="editing.sortOrder" :min="0" :precision="0" /></el-form-item><el-form-item v-if="dialogMode === 'create' && editing.productType === 'PHYSICAL'" label="初始库存"><el-input-number v-model="editing.stock" :min="0" /></el-form-item>
        <el-form-item v-if="editing.productType !== 'PHYSICAL'" :label="['METRO_COUPON', 'BARCODE_COUPON'].includes(editing.productType) ? '秘钥' : '兑换码'"><div class="coupon-editor"><div class="coupon-actions"><el-button @click="addCouponCode">+ 新增一条</el-button><el-button @click="chooseImport('coupon')">Excel 导入</el-button><el-button link type="primary" @click="downloadFile('/api/admin/products/coupon-codes/template', '券码导入模板.xlsx')">下载模板</el-button><el-button v-if="editing.productType === 'METRO_COUPON'" type="primary" plain :loading="qrTaskLoading" :disabled="qrTaskLoading" @click="chooseQrImages">上传二维码</el-button></div><div v-if="couponRows.length" class="coupon-existing"><div class="coupon-section-title">券码列表（{{ couponRows.length }}）</div><el-table :data="couponRows" row-key="id" size="small" max-height="260" border><el-table-column label="券码内容" min-width="260" show-overflow-tooltip><template #default="{ row }"><el-input v-if="row.pending" v-model="editing.couponCodes[row.pendingIndex]" :maxlength="editing.productType === 'BARCODE_COUPON' ? 80 : 500" :placeholder="['METRO_COUPON', 'BARCODE_COUPON'].includes(editing.productType) ? '请输入秘钥' : '请输入兑换码'" /><span v-else>{{ row.code_value }}</span></template></el-table-column><el-table-column label="领取状态" width="100"><template #default="{ row }"><el-tag :type="row.pending ? 'warning' : row.status === 'ASSIGNED' ? 'info' : 'success'" size="small">{{ row.pending ? '未入库' : row.status === 'ASSIGNED' ? '已领取' : '未领取' }}</el-tag></template></el-table-column><el-table-column label="操作" width="80" align="center"><template #default="{ row }"><el-button v-if="row.pending" link type="danger" @click="removeCouponCode(row.pendingIndex)">删除</el-button><el-button v-else link type="danger" :disabled="row.status === 'ASSIGNED'" @click="deleteCouponCode(row)">删除</el-button></template></el-table-column></el-table></div><div v-if="editing.productType === 'METRO_COUPON' && qrTask" class="qr-task"><div class="qr-task__summary"><span>任务 {{ qrTask.taskId || '' }} · {{ qrTask.status === 'PROCESSING' ? '处理中' : qrTask.status === 'COMPLETED' ? '已完成' : qrTask.status === 'PARTIAL_FAILED' ? '部分失败' : '处理失败' }}</span><span>成功 {{ qrTask.success_count || 0 }} / 失败 {{ qrTask.failed_count || 0 }} / 共 {{ qrTask.total_count || 0 }}</span></div><el-table :data="qrTask.items || []" size="small" max-height="200" border><el-table-column prop="original_name" label="图片" min-width="150" show-overflow-tooltip /><el-table-column label="状态" width="92"><template #default="{ row }"><el-tag size="small" :type="row.status === 'SUCCESS' ? 'success' : row.status === 'FAILED' ? 'danger' : 'warning'">{{ row.status === 'SUCCESS' ? '成功' : row.status === 'FAILED' ? '失败' : '处理中' }}</el-tag></template></el-table-column><el-table-column prop="code_value" label="识别券码" min-width="180" show-overflow-tooltip /><el-table-column prop="error_message" label="失败原因" min-width="150" show-overflow-tooltip /></el-table></div><div v-if="editing.productType === 'BARCODE_COUPON'" class="field-tip">条形码秘钥支持 1–80 位字母、数字及常用符号。</div><el-empty v-if="!couponRows.length" description="暂未添加券码" :image-size="52" /></div></el-form-item>
        <el-form-item v-if="editing.productType !== 'PHYSICAL'" label="每人限领"><el-input-number v-model="editing.perUserLimit" :min="0" :precision="0" /><span class="unit">张（0为不限）</span></el-form-item>
        <el-form-item v-if="editing.productType !== 'PHYSICAL'" label="限领周期"><el-select v-model="editing.claimPeriod" class="full-control"><el-option label="每日" value="DAILY" /><el-option label="每周" value="WEEKLY" /><el-option label="每月" value="MONTHLY" /><el-option label="每季度" value="QUARTERLY" /><el-option label="每年" value="YEARLY" /><el-option label="终身（历史规则）" value="LIFETIME" /></el-select></el-form-item>
        <el-form-item label="上线类型"><el-radio-group v-model="editing.publishMode"><el-radio-button label="IMMEDIATE">实时上线</el-radio-button><el-radio-button label="SCHEDULED">定时上线</el-radio-button></el-radio-group></el-form-item>
        <el-form-item v-if="editing.publishMode === 'SCHEDULED' && editing.status !== 'OFFLINE'" label="上线时间"><el-date-picker v-model="editing.publishAt" type="datetime" format="YYYY-MM-DD HH:mm:ss" value-format="YYYY-MM-DD HH:mm:ss" /></el-form-item>
        <el-form-item label="状态"><el-select v-model="editing.status"><el-option label="上架" value="ON_SALE" /><el-option v-if="editing.status === 'SCHEDULED'" label="待上线" value="SCHEDULED" /><el-option label="下架" value="OFFLINE" /></el-select></el-form-item><el-form-item label="说明"><RichTextEditor v-model="editing.description" /></el-form-item>
      </template>
      <template v-else-if="module === 'banners'">
        <el-form-item label="图片"><el-input v-model="editing.imageUrl" placeholder="上传后自动填写图片地址" /><el-upload class="inline-upload" action="/api/admin/uploads" :headers="uploadHeaders" :show-file-list="false" accept="image/*" :disabled="uploading" :http-request="uploadImage" :on-success="uploadSuccess" :on-error="imageUploadError"><el-button :loading="uploading" :disabled="uploading">上传图片</el-button></el-upload><el-image v-if="editing.imageUrl" :src="editing.imageUrl" fit="contain" style="width: 220px; height: 100px; margin-left: 12px" /><span class="upload-size-tip">建议尺寸：1500 × 840 px（约 16:9）</span></el-form-item>
        <el-form-item label="开始时间"><el-date-picker v-model="editing.startTime" class="date-time-picker" type="datetime" format="YYYY-MM-DD HH:mm:ss" value-format="YYYY-MM-DD HH:mm:ss" placeholder="选择开始时间" /></el-form-item>
        <el-form-item label="结束时间"><el-date-picker v-model="editing.endTime" class="date-time-picker" type="datetime" format="YYYY-MM-DD HH:mm:ss" value-format="YYYY-MM-DD HH:mm:ss" placeholder="选择结束时间" /></el-form-item>
        <el-form-item label="是否关联"><el-select v-model="editing.linkType" class="full-control" @change="editing.activityId = null; editing.questionnaireId = null"><el-option label="无关联" value="NONE" /><el-option label="调查问卷" value="QUESTIONNAIRE" /><el-option label="活动" value="ACTIVITY" /></el-select></el-form-item>
        <el-form-item v-if="editing.linkType === 'QUESTIONNAIRE'" label="关联问卷"><el-select v-model="editing.questionnaireId" class="full-control" filterable placeholder="请选择调查问卷"><el-option v-for="questionnaire in questionnaires" :key="questionnaire.id" :label="questionnaire.name" :value="questionnaire.id" /></el-select></el-form-item>
        <el-form-item v-if="editing.linkType === 'ACTIVITY'" label="关联活动"><el-select v-model="editing.activityId" class="full-control" filterable placeholder="请选择活动"><el-option v-for="activity in activities" :key="activity.id" :label="activity.title" :value="activity.id" /></el-select></el-form-item>
        <el-form-item label="启用"><el-switch v-model="editing.enabled" /></el-form-item>
        <el-form-item label="排序"><el-input-number v-model="editing.sortOrder" :min="0" :precision="0" /></el-form-item>
      </template>
      <template v-else-if="module === 'content' && ['USER_SERVICE_AGREEMENT', 'PRIVACY_POLICY'].includes(editing.contentType)">
        <el-form-item label="协议名称"><el-input v-model="editing.title" maxlength="200" /></el-form-item>
        <el-form-item label="协议内容"><RichTextEditor v-model="editing.content" /></el-form-item>
        <el-form-item label="启用"><el-switch v-model="editing.enabled" /></el-form-item>
      </template>
      <template v-else-if="module === 'content' && String(editing.contentType || '').startsWith('REWARD_')">
        <el-form-item label="配置项"><el-input v-model="editing.title" disabled /></el-form-item>
        <el-form-item label="奖励积分"><el-input-number v-model="editing.rewardPoints" :min="1" :max="100000" :precision="0" /><span class="unit">积分</span></el-form-item>
      </template>
      <template v-else-if="module === 'content' && ['DEFAULT_ACTIVITY_IMAGE','DEFAULT_QUESTIONNAIRE_IMAGE'].includes(editing.contentType)">
        <el-form-item label="配置项"><el-input v-model="editing.title" disabled /></el-form-item>
        <el-form-item label="默认图片"><el-input v-model="editing.imageUrl" placeholder="上传后自动填写图片地址" /><el-upload class="inline-upload" action="/api/admin/uploads" :headers="uploadHeaders" :show-file-list="false" accept="image/*" :disabled="uploading" :http-request="uploadImage" :on-success="uploadSuccess" :on-error="imageUploadError"><el-button :loading="uploading" :disabled="uploading">上传图片</el-button></el-upload><el-image v-if="editing.imageUrl" :src="editing.imageUrl" fit="contain" style="width:220px;height:120px;margin-left:12px" /></el-form-item>
        <el-form-item label="启用"><el-switch v-model="editing.enabled" /></el-form-item>
      </template>
      <template v-else>
        <el-form-item label="内容类型"><el-select v-model="editing.contentType" disabled><el-option v-for="t in ['ABOUT','RULES','SERVICE','PRODUCT_NOTICE','ORDER_SUCCESS','ORDER_RECORD']" :key="t" :value="t" /></el-select></el-form-item><el-form-item label="名称"><el-input v-model="editing.title" disabled /></el-form-item>
        <el-form-item label="图片"><el-input v-model="editing.imageUrl" /><el-upload class="inline-upload" action="/api/admin/uploads" :headers="uploadHeaders" :show-file-list="false" accept="image/*" :disabled="uploading" :http-request="uploadImage" :on-success="uploadSuccess" :on-error="imageUploadError"><el-button :loading="uploading" :disabled="uploading">上传图片</el-button></el-upload><span class="upload-size-tip">建议宽度：1200 px，比例可按内容需要调整</span></el-form-item>
        <el-form-item label="内容"><RichTextEditor v-model="editing.content" /></el-form-item>
        <el-form-item label="地址"><el-input v-model="editing.address" /></el-form-item>
        <el-form-item v-if="editing.contentType === 'SERVICE'" label="地图位置"><AmapLocationPicker v-model:longitude="editing.longitude" v-model:latitude="editing.latitude" :address="editing.address" /></el-form-item>
        <el-form-item v-if="editing.contentType === 'SERVICE'" label="经度"><el-input-number v-model="editing.longitude" :precision="7" :step="0.000001" /></el-form-item>
        <el-form-item v-if="editing.contentType === 'SERVICE'" label="纬度"><el-input-number v-model="editing.latitude" :precision="7" :step="0.000001" /></el-form-item>
        <el-form-item label="启用"><el-switch v-model="editing.enabled" /></el-form-item>
      </template>
    </el-form>
    <template v-if="!['qr','activityQr'].includes(dialogMode)" #footer><el-button @click="dialog = false">取消</el-button><el-button type="primary" @click="save">保存</el-button></template>
  </el-dialog>
  <el-dialog v-model="productTypeDialog" title="选择商品类型" width="520px">
    <div class="product-type-grid">
      <button type="button" @click="beginProductCreate('PHYSICAL')"><strong>实体商品</strong><span>使用现有库存及人工核销流程</span></button>
      <button type="button" @click="beginProductCreate('METRO_COUPON')"><strong>二维码券</strong><span>输入秘钥，领取后展示二维码</span></button>
      <button type="button" @click="beginProductCreate('BARCODE_COUPON')"><strong>条形码券</strong><span>输入秘钥，领取后展示条形码</span></button>
      <button type="button" @click="beginProductCreate('COFFEE_COUPON')"><strong>兑换券</strong><span>输入兑换码，领取后展示可复制兑换码</span></button>
    </div>
  </el-dialog>
  <el-dialog v-model="reviewDialog" :title="`报名审核 - ${reviewActivity?.title || ''}`" width="980px">
    <div class="review-toolbar"><el-input v-model="reviewName" placeholder="姓名模糊查询" clearable @keyup.enter="loadReviews" /><el-input v-model="reviewSchool" placeholder="学校模糊查询" clearable @keyup.enter="loadReviews" /><el-button @click="loadReviews">查询</el-button><el-button type="primary" :disabled="!reviewSelected.length" @click="reviewBatch('APPROVE')">批量通过</el-button><el-button type="danger" :disabled="!reviewSelected.length" @click="reviewBatch('REJECT')">批量拒绝</el-button></div>
    <el-table v-loading="reviewLoading" :data="reviewRows" row-key="id" @selection-change="reviewSelected = $event"><el-table-column type="selection" width="48" :selectable="(row: any) => row.status !== 'CHECKED_IN' && row.status !== 'REGISTERED'" /><el-table-column prop="real_name" label="姓名" /><el-table-column prop="registration_phone" label="手机号" min-width="130"><template #default="{ row }">{{ row.registration_phone || '-' }}</template></el-table-column><el-table-column prop="graduation_school" label="学校" min-width="160" /><el-table-column prop="major_direction" label="专业" min-width="140" /><el-table-column prop="grade_year" label="级数"><template #default="{ row }">{{ row.grade_year ? `${row.grade_year}级` : '-' }}</template></el-table-column><el-table-column label="备注" min-width="210"><template #default="{ row }"><div v-if="row.review_note" class="review-note-cell"><el-tooltip :content="row.review_note" placement="top"><span class="review-note-text">{{ reviewNotePreview(row.review_note) }}</span></el-tooltip><small class="review-note-admin">修改人：{{ row.review_note_admin_name || '管理员' }}</small><el-button link type="primary" @click="openReviewNote(row)">编辑</el-button></div><el-button v-else link type="primary" @click="openReviewNote(row)">增加备注</el-button></template></el-table-column><el-table-column label="拒绝原因" min-width="180"><template #default="{ row }"><el-tooltip v-if="row.reject_reason" :content="row.reject_reason" placement="top"><span class="review-reject-reason">{{ row.reject_reason }}</span></el-tooltip><span v-else>-</span></template></el-table-column><el-table-column prop="status" label="状态"><template #default="{ row }">{{ displayValue('status', row.status) }}</template></el-table-column><el-table-column label="操作" width="140"><template #default="{ row }"><el-button link type="success" :disabled="row.status === 'CHECKED_IN' || row.status === 'REGISTERED'" @click="reviewBatch('APPROVE', [row])">通过</el-button><el-button link type="danger" :disabled="row.status === 'CHECKED_IN' || row.status === 'REJECTED'" @click="reviewBatch('REJECT', [row])">拒绝</el-button></template></el-table-column></el-table>
  </el-dialog>
  <el-dialog v-model="reviewNoteDialog" :title="reviewNoteRow?.review_note ? '编辑备注' : '增加备注'" width="520px"><el-input v-model="reviewNoteText" type="textarea" :rows="5" maxlength="1000" show-word-limit placeholder="请输入内部审核备注" /><template #footer><el-button v-if="reviewNoteRow?.review_note" type="danger" plain @click="deleteReviewNote">删除备注</el-button><el-button @click="reviewNoteDialog = false">取消</el-button><el-button type="primary" @click="saveReviewNote">保存</el-button></template></el-dialog>
  <QuestionnaireResults v-if="module === 'questionnaires'" v-model="resultsDialog" :questionnaire="resultsQuestionnaire" />
  <el-dialog v-model="userDetailDialog" title="用户详情" width="720px">
    <div v-loading="userDetailLoading" class="user-detail" v-if="userDetail">
      <div class="user-detail__summary">
        <el-avatar :size="64" :src="userDetail.avatar_url || undefined">{{ (userDetail.nickname || '用户').slice(0, 1) }}</el-avatar>
        <div><h3>{{ userDetail.nickname || '未设置昵称' }}</h3><p>{{ userDetail.phone || '未授权手机号' }}</p></div>
        <div class="user-detail__points"><small>当前积分</small><strong>{{ userDetail.points || 0 }}</strong></div>
      </div>
      <el-descriptions :column="2" border>
        <el-descriptions-item label="用户编号">{{ userDetail.id }}</el-descriptions-item>
        <el-descriptions-item label="账号状态">{{ displayValue('status', userDetail.status) }}</el-descriptions-item>
        <el-descriptions-item label="真实姓名">{{ userDetail.real_name || '-' }}</el-descriptions-item>
        <el-descriptions-item label="年龄">{{ userDetail.age || '-' }}</el-descriptions-item>
        <el-descriptions-item label="出生日期">{{ userDetail.birth_date || '-' }}</el-descriptions-item>
        <el-descriptions-item label="级数">{{ userDetail.grade_year ? `${userDetail.grade_year}级` : '-' }}</el-descriptions-item>
        <el-descriptions-item label="毕业院校">{{ userDetail.graduation_school || '-' }}</el-descriptions-item>
        <el-descriptions-item label="专业方向">{{ userDetail.major_direction || '-' }}</el-descriptions-item>
        <el-descriptions-item label="所在城市">{{ userDetail.city || '-' }}</el-descriptions-item>
        <el-descriptions-item label="注册时间">{{ formatDateTime(userDetail.created_at) }}</el-descriptions-item>
      </el-descriptions>
      <h4 class="user-detail__heading">积分明细</h4>
      <el-table :data="(userDetail.pointLogs || []).slice(0, 20)" max-height="260" empty-text="暂无积分记录">
        <el-table-column prop="created_at" label="时间" min-width="180"><template #default="{ row }">{{ formatDateTime(row.created_at) }}</template></el-table-column>
        <el-table-column prop="amount" label="变动" width="90" />
        <el-table-column prop="balance" label="余额" width="90" />
        <el-table-column prop="remark" label="说明" min-width="220" show-overflow-tooltip />
      </el-table>
    </div>
  </el-dialog>
  <AdminPasswordDialog v-model="passwordDialog" />
</template>
