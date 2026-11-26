import { request } from '../../utils/request'

function normalizeBanners(banners: any) {
  if (!Array.isArray(banners)) return []
  return banners
    // A banner can be display-only, so an activity relation is optional.
    .filter((banner: any) => banner && (banner.image_url || banner.imageUrl))
    .map((banner: any) => ({
      ...banner,
      imageUrl: banner.image_url || banner.imageUrl,
      activityId: banner.activity_id ?? banner.activityId ?? '',
      questionnaireId: banner.questionnaire_id ?? banner.questionnaireId ?? '',
      linkType: banner.link_type || banner.linkType || (banner.activity_id ? 'ACTIVITY' : 'NONE'),
    }))
}

function normalizeQuestionnaire(questionnaire: any) {
  if (!questionnaire) return null
  return {
    ...questionnaire,
    popupImageUrl: questionnaire.effective_image_url || questionnaire.popup_image_url || questionnaire.popupImageUrl || '',
    popupTitle: questionnaire.popup_title || questionnaire.popupTitle || '',
    headerTitle: questionnaire.header_title || questionnaire.headerTitle || '',
    rewardPoints: Number(questionnaire.reward_points ?? questionnaire.rewardPoints ?? 100),
  }
}

Page({
  data: {
    banners: [],
    activities: [],
    points: 0,
    about: [],
    showAbout: false,
    aboutTitle: '关于我们',
    aboutImageUrl: '',
    aboutContent: '',
    questionnaire: null as any,
    loading: true,
    showSurvey: false,
    dontShowSurveyAgain: false,
    userName: '',
  },
  onShow() {
    this.openPendingQuestionnaire()
    const tab = this.getTabBar && this.getTabBar()
    if (tab) tab.setData({ selected: 0 })
    const user = getApp<IAppOption>().globalData.user as any
    request<any>('/mini/home', { silent: true })
      .catch((error) => error?.code === 'NOT_FOUND' ? request<any>('/mini/home', { silent: true }) : Promise.reject(error))
      .then((d) => {
        const questionnaire = normalizeQuestionnaire(d.questionnaire)
        this.setData({
          ...d,
          banners: normalizeBanners(d.banners),
          questionnaire,
          aboutTitle: d.about?.[0]?.title || '关于我们',
          aboutImageUrl: d.about?.[0]?.image_url || d.about?.[0]?.imageUrl || '',
          aboutContent: d.about?.[0]?.content || '',
          loading: false,
          userName: getDisplayName(d.user || user, !!getApp<IAppOption>().globalData.token),
          showSurvey: !!(questionnaire && !questionnaire.completedThisMonth),
        })
        if (d.user) {
          const app = getApp<IAppOption>()
          app.globalData.user = { ...(app.globalData.user || {}), ...d.user }
        }
      })
      .catch(() => this.setData({ loading: false, banners: [], questionnaire: null, aboutImageUrl: '', showSurvey: false, userName: getDisplayName(user, !!getApp<IAppOption>().globalData.token) }))
  },
  openPendingQuestionnaire() {
    const app = getApp<IAppOption>()
    const questionnaireId = String((app.globalData as any).pendingQuestionnaireId || '').trim()
    if (!questionnaireId) return
    ;(app.globalData as any).pendingQuestionnaireId = ''
    setTimeout(() => wx.navigateTo({
      url: `/pages/questionnaire/questionnaire?id=${encodeURIComponent(questionnaireId)}`,
      fail: () => {
        ;(app.globalData as any).pendingQuestionnaireId = questionnaireId
        wx.showToast({ title: '问卷打开失败，请重试', icon: 'none' })
      },
    }), 100)
  },
  openAbout() {
    this.setData({ showAbout: true })
  },
  closeAbout() {
    this.setData({ showAbout: false })
  },
  openBanner(e: WechatMiniprogram.TouchEvent) {
    const type = e.currentTarget.dataset.linkType
    const activityId = e.currentTarget.dataset.activityId
    const questionnaireId = e.currentTarget.dataset.questionnaireId
    if (type === 'QUESTIONNAIRE' && questionnaireId) return wx.navigateTo({ url: `/pages/questionnaire/questionnaire?id=${encodeURIComponent(questionnaireId)}` })
    if (type === 'ACTIVITY' && activityId) return wx.navigateTo({ url: `/pages/activity-detail/activity-detail?id=${encodeURIComponent(activityId)}` })
  },
  toggleSurveyDismiss() {
    this.setData({ dontShowSurveyAgain: !this.data.dontShowSurveyAgain })
  },
  async saveSurveyDismissal(q: any) {
    if (!this.data.dontShowSurveyAgain || !q?.id) return true
    try {
      await request(`/mini/questionnaires/${q.id}/dismiss-popup`, { method: 'POST', silent: true })
      return true
    } catch (_error) {
      wx.showToast({ title: '设置失败，请重试', icon: 'none' })
      return false
    }
  },
  async closeSurvey() {
    const q: any = this.data.questionnaire
    if (!(await this.saveSurveyDismissal(q))) return
    this.setData({ showSurvey: false, dontShowSurveyAgain: false })
  },
  async goSurvey() {
    const q: any = this.data.questionnaire
    if (!(await this.saveSurveyDismissal(q))) return
    wx.navigateTo({ url: q?.id ? `/pages/questionnaire/questionnaire?id=${q.id}` : '/pages/questionnaire/questionnaire' })
  },
  noop() {},
  onShareAppMessage() { return { title: '鄞领π', path: '/pages/home/home' } },
  onShareTimeline() { return { title: '鄞领π', query: '' } },
})

function getDisplayName(user: any, loggedIn: boolean) {
  if (!loggedIn) return ''
  const realName = user?.realName || user?.real_name
  const nickname = user?.nickname
  return String(realName || nickname || '微信用户').trim()
}
