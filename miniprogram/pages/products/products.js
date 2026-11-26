const { request } = require('../../utils/request')
Page({
  data: { items: [], loading: true, loadingMore: false, page: 1, hasMore: true, allLoaded: false },
  onShow() {
    const tab = this.getTabBar && this.getTabBar()
    if (tab) tab.setData({ selected: 3 })
    this.load()
  },
  onPullDownRefresh() {
    this.load().finally(wx.stopPullDownRefresh)
  },
  load() {
    this.setData({ items: [], loading: true, loadingMore: false, page: 1, hasMore: true, allLoaded: false })
    return this.loadPage(1, [])
      .catch(() => this.setData({ loading: false }))
  },
  loadPage(page, currentItems) {
    currentItems = currentItems || this.data.items
    if (this.data.loadingMore || (page > 1 && !this.data.hasMore)) return Promise.resolve()
    this.setData({ loadingMore: true })
    return request(`/mini/products/page?page=${page}`)
      .then((result) => {
        const items = page === 1 ? (result.items || []) : currentItems.concat(result.items || [])
        const hasMore = !!result.hasMore
        this.setData({ items, page, hasMore, loading: false, loadingMore: false, allLoaded: !hasMore })
      })
      .catch((error) => { this.setData({ loading: false, loadingMore: false }); throw error })
  },
  onReachBottom() {
    if (this.data.hasMore && !this.data.loadingMore) this.loadPage(this.data.page + 1, this.data.items)
  },
  open(e) {
    wx.navigateTo({ url: `/pages/product-detail/product-detail?id=${e.currentTarget.dataset.id}` })
  },
  onShareAppMessage() { return { title: '积分商品', path: '/pages/products/products' } },
  onShareTimeline() { return { title: '积分商品', query: '' } },
})
