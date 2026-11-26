const { request } = require('../../utils/request')
Page({
  data: { items: [], displayItems: [], loading: true, currentLoading: false, currentHasMore: true, currentPage: 0, endedLoading: false, endedHasMore: true, endedPage: 0, allLoaded: false, keyword: '' },
  loadVersion: 0,
  onShow() {
    const tab = this.getTabBar && this.getTabBar()
    if (tab) tab.setData({ selected: 1 })
    this.load()
  },
  onPullDownRefresh() {
    this.load().finally(wx.stopPullDownRefresh)
  },
  load() {
    this.loadVersion += 1
    this.setData({ loading: true, currentLoading: false, currentHasMore: true, currentPage: 0, endedLoading: false, endedHasMore: true, endedPage: 0, allLoaded: false, items: [], displayItems: [] })
    return this.loadCurrent(1, [])
  },
  loadCurrent(page, currentItems) {
    currentItems = currentItems || this.data.items
    if (this.data.currentLoading || (page > 1 && !this.data.currentHasMore)) return Promise.resolve()
    const version = this.loadVersion
    this.setData({ currentLoading: true })
    return request(`/mini/activities/page?page=${page}`)
      .then((result) => {
        if (version !== this.loadVersion) return
        const items = page === 1 ? (result.items || []) : currentItems.concat(result.items || [])
        const hasMore = !!result.hasMore
        this.setData({ items, currentPage: page, currentHasMore: hasMore, currentLoading: false, loading: false })
        this.applySearch(items, this.data.keyword)
        if (!hasMore) return this.loadEnded(1, items)
      })
      .catch(() => {
        if (version === this.loadVersion) this.setData({ currentLoading: false, loading: false })
      })
  },
  loadEnded(page, currentItems) {
    currentItems = currentItems || this.data.items
    if (this.data.endedLoading || (page > 1 && !this.data.endedHasMore)) return Promise.resolve()
    const version = this.loadVersion
    this.setData({ endedLoading: true })
    return request(`/mini/activities/ended?page=${page}`)
      .then((result) => {
        if (version !== this.loadVersion) return
        const known = new Set(currentItems.map((item) => String(item.id)))
        const hasEnded = currentItems.some((item) => item.ended)
        const ended = (result.items || []).filter((item) => !known.has(String(item.id))).map((item, index) => Object.assign({}, item, { ended: true, endedSectionStart: !hasEnded && index === 0 }))
        const items = currentItems.concat(ended)
        const endedHasMore = !!result.hasMore
        this.setData({ items, endedPage: page, endedHasMore, endedLoading: false, allLoaded: !endedHasMore })
        this.applySearch(items, this.data.keyword)
      })
      .catch(() => {
        if (version === this.loadVersion) this.setData({ endedLoading: false })
      })
  },
  onReachBottom() {
    if (this.data.currentLoading || this.data.endedLoading) return
    if (this.data.currentHasMore) return this.loadCurrent(this.data.currentPage + 1)
    if (this.data.endedHasMore) return this.loadEnded(this.data.endedPage + 1)
  },
  applySearch(items, keyword) { this.setData({ displayItems: keyword ? items.filter((item) => String(item.title || '').toLowerCase().includes(keyword)) : items }) },
  search(e) {
    const keyword = String(e.detail.value || '')
      .trim()
      .toLowerCase()
    this.setData({ keyword })
    this.applySearch(this.data.items, keyword)
  },
  open(e) {
    wx.navigateTo({
      url: `/pages/activity-detail/activity-detail?id=${e.currentTarget.dataset.id}`,
    })
  },
  onShareAppMessage() { return { title: '活动报名', path: '/pages/activities/activities' } },
  onShareTimeline() { return { title: '活动报名', query: '' } },
})
