const assert = require('node:assert/strict')
const { resolve } = require('node:path')
const { test } = require('node:test')
const { runInNewContext } = require('node:vm')

const entry = resolve(__dirname, '../src/views/Workbench.vue')
const compiled = Promise.all([import('vite'), import('@vitejs/plugin-vue')]).then(([{ build }, { default: vue }]) => build({
  configFile: false,
  logLevel: 'silent',
  // Expose the editor's setup bindings so we can exercise the real create/edit and save handlers.
  plugins: [vue({ features: { prodDevtools: true } })],
  build: {
    write: false,
    minify: false,
    lib: { entry, formats: ['cjs'] },
    rolldownOptions: { external: id => !id.startsWith(entry) && !id.includes('plugin-vue') }
  }
})).then(output => (Array.isArray(output) ? output[0] : output).output[0].code)

const schedule = { startTime: '2026-12-01 00:00:00', endTime: '2026-12-31 23:59:59' }

async function editor(detail) {
  const requests = []
  const record = method => (path, body) => requests.push({ method, path, body: JSON.parse(JSON.stringify(body)) })
  const modules = {
    vue: { ...require('vue'), onMounted() {}, onBeforeUnmount() {} },
    'vue-router': { useRouter: () => ({}) },
    '../stores/session': { useSession: () => ({}) },
    '../api': { get: async () => detail, post: record('POST'), put: record('PUT') },
    'element-plus': { ElMessage: { success() {}, error: assert.fail } }
  }
  const module = { exports: {} }
  runInNewContext(await compiled, { module, exports: module.exports, require: id => modules[id] || {} })
  const form = module.exports.setup({ module: 'questionnaires' }, { expose() {} })
  return { form, requests }
}

test('creating a text-only questionnaire omits the hidden default choices', async () => {
  const { form, requests } = await editor()
  form.create()
  Object.assign(form.editing, schedule, { name: '意见反馈' })
  form.addQuestion()
  Object.assign(form.editing.questions[0], { questionType: 'TEXT', title: '您的建议' })
  await form.save()
  assert.equal(requests[0].method, 'POST')
  assert.equal(requests[0].path, '/admin/questionnaires')
  assert.deepEqual(requests[0].body.questions, [
    { questionType: 'TEXT', title: '您的建议', required: true, options: [], allowOther: false }
  ])
})

test('editing a mixed questionnaire preserves saved choices and strips hidden Other from a new text question', async () => {
  const questions = [
    { id: 4, question_type: 'SINGLE', title: '是否参加', required: true, options_json: '["是","否"]', allow_other: false },
    { id: 5, question_type: 'MULTIPLE', title: '渠道', required: false, options_json: '["网站","朋友","其他"]', allow_other: true }
  ]
  const { form, requests } = await editor({ id: 8, start_time: schedule.startTime, end_time: schedule.endTime, hasResponses: true, questions })
  await form.edit({ id: 8 })
  form.addQuestion()
  const draft = form.editing.questions[2]
  form.setAllowOther(draft, true)
  Object.assign(draft, { title: '补充说明', questionType: 'TEXT', required: false })
  await form.save()
  assert.equal(requests[0].method, 'PUT')
  assert.equal(requests[0].path, '/admin/questionnaires/8')
  assert.deepEqual(requests[0].body.questions, [
    { id: 4, questionType: 'SINGLE', title: '是否参加', required: true, options: ['是', '否'], allowOther: false },
    { id: 5, questionType: 'MULTIPLE', title: '渠道', required: false, options: ['网站', '朋友', '其他'], allowOther: true },
    { questionType: 'TEXT', title: '补充说明', required: false, options: [], allowOther: false }
  ])
  assert.deepEqual(Array.from(draft.options), ['选项一', '选项二', '其他'])
  assert.equal(draft.allowOther, true)
})
