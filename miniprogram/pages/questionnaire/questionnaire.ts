import { request, requireLogin } from '../../utils/request'

function normalizeDescription(value: unknown) {
  if (value == null) return ''
  const description = String(value).trim()
  return description.toLowerCase() === 'null' ? '' : description
}

function questionnaireIdFromOptions(options: any) {
  if (options?.source === 'checkin') return ''
  const directId = String(options?.id || '').trim()
  if (directId) return directId
  const rawScene = String(options?.scene || '').trim()
  if (rawScene) {
    try { return decodeURIComponent(rawScene).replace(/^(?:id|questionnaire|q)=/i, '').trim() } catch { return rawScene.replace(/^(?:id|questionnaire|q)=/i, '').trim() }
  }
  return String((getApp<IAppOption>().globalData as any).pendingQuestionnaireId || '').trim()
}

function questionSelection(question: any, answer: any) {
  const value = answer != null && typeof answer === 'object' && !Array.isArray(answer) ? answer.value : answer
  const selected = Array.isArray(value) ? value : [value]
  return {
    ...question,
    options: question.options.map((option: any) => ({ ...option, checked: selected.includes(option.value) })),
    showOther: !!question.allow_other && selected.includes('其他'),
  }
}

Page({
  data: { questionnaire: null, questions: [], answers: {} as any, submitting: false, otherInputs: {} as any, loading: true, loadError: false, requestedQuestionnaireId: '' },
  onLoad(options: any) {
    const questionnaireId = questionnaireIdFromOptions(options)
    ;(getApp<IAppOption>().globalData as any).pendingQuestionnaireId = ''
    this.setData({ requestedQuestionnaireId: questionnaireId })
    this.loadQuestionnaire(questionnaireId)
  },
  loadQuestionnaire(questionnaireId = '') {
    this.setData({ loading: true, loadError: false })
    return requireLogin()
      .then(() => request<any>(questionnaireId
        ? `/mini/questionnaires/${encodeURIComponent(questionnaireId)}`
        : '/mini/questionnaires/active', { silent: true }))
      .then((q) => {
        if (!q) {
          this.setData({ questionnaire: null, questions: [], answers: {}, otherInputs: {}, loading: false, loadError: false })
          return
        }
        const answers = q.submittedAnswers ?? {}
        this.setData({
          questionnaire: {
            ...q,
            description: normalizeDescription(q.description),
            headerTitle: q.header_title || q.headerTitle || '',
            effectiveImageUrl: q.effective_image_url || q.popup_image_url || '',
            rewardPoints: Number(q.reward_points ?? q.rewardPoints ?? 100),
            hasSubmittedAnswers: q.submittedAnswers != null,
          },
          answers,
          otherInputs: {},
          questions: (q.questions || []).map((x: any) => {
            const options = JSON.parse(x.options_json || '[]')
            if (x.allow_other && !options.includes('其他')) options.push('其他')
            return questionSelection({ ...x, options: options.map((value: string) => ({ value })) }, answers[x.id])
          }),
          loading: false,
          loadError: false,
        })
      })
      .catch(() => this.setData({ questionnaire: null, questions: [], answers: {}, otherInputs: {}, loading: false, loadError: true }))
  },
  retryLoad() {
    this.loadQuestionnaire(this.data.requestedQuestionnaireId)
  },
  back() {
    wx.navigateBack({ fail: () => this.home() })
  },
  home() {
    wx.switchTab({ url: '/pages/home/home' })
  },
  change(e: any) {
    if ((this.data.questionnaire as any)?.completedThisMonth) return
    const id = String(e.currentTarget.dataset.id)
    const question: any = (this.data.questions as any[]).find((item: any) => String(item.id) === id)
    const value = e.detail.value
    const answer = question?.allow_other ? { value, otherText: this.data.otherInputs[id] || '' } : value
    if (question?.question_type === 'TEXT') {
      this.setData({ [`answers.${id}`]: answer })
      return
    }
    const questions = (this.data.questions as any[]).map((item: any) => String(item.id) === id
      ? questionSelection(item, answer)
      : item)
    this.setData({ [`answers.${id}`]: answer, questions })
  },
  inputOther(e: any) {
    if ((this.data.questionnaire as any)?.completedThisMonth) return
    const id = String(e.currentTarget.dataset.id)
    const value = e.detail.value
    const current: any = this.data.answers[id]
    this.setData({ [`otherInputs.${id}`]: value, [`answers.${id}`]: { value: current?.value || '', otherText: value } })
  },
  submit() {
    const q: any = this.data.questionnaire
    if (!q || q.completedThisMonth || this.data.submitting) return
    this.setData({ submitting: true })
    request(`/mini/questionnaires/${q.id}/submit`, {
      method: 'POST',
      data: { answers: this.data.answers },
    })
      .then(() =>
        wx.showModal({
          title: '提交成功',
          content: `已获得${Number(q.rewardPoints) || 100}积分`,
          showCancel: false,
          success: () => wx.navigateBack(),
        })
      )
      .catch(() => this.setData({ submitting: false }))
  },
  onShareAppMessage() { const q: any = this.data.questionnaire || {}; return { title: q.name || '调查问卷', path: `/pages/questionnaire/questionnaire${q.id ? `?id=${q.id}` : ''}`, imageUrl: q.effectiveImageUrl } },
  onShareTimeline() { const q: any = this.data.questionnaire || {}; return { title: q.name || '调查问卷', query: q.id ? `id=${q.id}` : '', imageUrl: q.effectiveImageUrl } },
})
