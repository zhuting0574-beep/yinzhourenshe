import { request, requireLogin } from '../../utils/request'
Page({
  data: { item: null as any, submitting: false, countdownText: '', service: null as any, showPhysicalPickupInfo: false, pickupNotice: '<p>点击兑换后请在周一至周五 9:00-17:00</p><p>来“鄞领π”鄞州区大学生就业创业综合服务中心领取</p><p>暂不支持快递运输，敬请谅解！</p>', successNotice: '请在30个自然日内到服务点领取' },
  productId: '',
  countdownTimer: 0 as any,
  stockRefreshTimer: 0 as any,
  serverTimeOffset: 0,
  productRequesting: false,
  refreshAfterCountdown: false,
  onLoad(o: any) {
    this.productId = String(o.id || '')
    this.loadProduct()
    request<any[]>('/mini/content/SERVICE')
      .then((items) => this.setData({ service: items[0] || null }))
      .catch(() => {})
    request<any[]>('/mini/content/PRODUCT_NOTICE')
      .then((items) => this.setData({ pickupNotice: items[0]?.content || this.data.pickupNotice }))
      .catch(() => {})
    request<any[]>('/mini/content/ORDER_SUCCESS')
      .then((items) => this.setData({ successNotice: stripHtml(items[0]?.content) || this.data.successNotice }))
      .catch(() => {})
  },
  onShow() {
    this.loadProduct()
    this.startStockRefresh()
  },
  onHide() {
    this.stopCountdown()
    this.stopStockRefresh()
  },
  onUnload() {
    this.stopCountdown()
    this.stopStockRefresh()
  },
  loadProduct(afterCountdown = false) {
    if (!this.productId) return
    if (this.productRequesting) {
      this.refreshAfterCountdown = this.refreshAfterCountdown || afterCountdown
      return
    }
    this.productRequesting = true
    request<any>(`/mini/products/${this.productId}`).then((item) => {
      const launchRefresh = afterCountdown || this.refreshAfterCountdown
      this.refreshAfterCountdown = false
      this.stopCountdown()
      const serverTime = parseDateTime(item?.server_time)
      this.serverTimeOffset = Number.isFinite(serverTime) ? serverTime - Date.now() : 0
      this.setData({ item, countdownText: '', showPhysicalPickupInfo: item?.product_type === 'PHYSICAL' })
      if (item?.is_prelaunch) this.startCountdown()
      else if (launchRefresh && Number(item?.stock || 0) <= 0) {
        wx.showModal({ title: '兑换失败', content: '商品已兑完，请选择其他商品', showCancel: false })
      }
    }).catch(() => {}).then(() => {
      this.productRequesting = false
      if (this.refreshAfterCountdown) this.loadProduct(true)
    })
  },
  startCountdown() {
    this.stopCountdown()
    const tick = () => {
      const item: any = this.data.item
      if (!item?.is_prelaunch || !item.publish_at) return this.setData({ countdownText: '' })
      const target = parseDateTime(item.publish_at)
      const remaining = target - (Date.now() + this.serverTimeOffset)
      if (!Number.isFinite(target) || remaining <= 0) {
        this.stopCountdown()
        this.loadProduct(true)
        return
      }
      this.setData({ countdownText: formatCountdown(remaining) })
    }
    tick()
    this.countdownTimer = setInterval(tick, 1000) as any
  },
  stopCountdown() {
    if (this.countdownTimer) clearInterval(this.countdownTimer)
    this.countdownTimer = 0
  },
  startStockRefresh() {
    this.stopStockRefresh()
    this.stockRefreshTimer = setInterval(() => {
      if (!this.data.item?.is_prelaunch) this.loadProduct()
    }, 15000) as any
  },
  stopStockRefresh() {
    if (this.stockRefreshTimer) clearInterval(this.stockRefreshTimer)
    this.stockRefreshTimer = 0
  },
  back() {
    wx.navigateBack({ fail: () => this.home() })
  },
  home() {
    wx.switchTab({ url: '/pages/home/home' })
  },
  navigate() {
    const s: any = this.data.service
    if (s)
      wx.openLocation({
        latitude: Number(s.latitude),
        longitude: Number(s.longitude),
        name: s.title,
        address: s.address,
      })
  },
  openLogin() {
    const item: any = this.data.item
    const app = getApp()
    if (item && item.id != null) app.globalData.pendingRoute = `/pages/product-detail/product-detail?id=${item.id}`
    wx.navigateTo({ url: '/pages/login/login' })
  },
  redeem() {
    const item: any = this.data.item
    if (!item || this.data.submitting) return
    if (item.is_prelaunch) return wx.showToast({ title: this.data.countdownText || '商品尚未开兑', icon: 'none' })
    const app = getApp()
    if (!app.globalData.token) return this.openLogin()
    wx.showModal({
      title: '确认兑换',
      content: `将使用${item.points_cost}积分兑换${item.name}`,
      success: (r) => {
        if (!r.confirm) return
        this.setData({ submitting: true })
        requireLogin()
          .then(() =>
            request('/mini/orders', {
              method: 'POST',
              silent: true,
              data: { productId: item.id, requestId: `${Date.now()}-${item.id}` },
            })
          )
          .then((order: any) =>
            wx.showModal({
              title: '兑换成功',
              content: successNoticeFor(order?.product_type || item.product_type, this.data.successNotice),
              showCancel: false,
              success: () => wx.navigateTo({ url: '/pages/orders/orders' }),
            })
          )
          .catch((error: any) => {
            this.setData({ submitting: false })
            if (error && (error.statusCode === 401 || error.statusCode === 403)) return this.openLogin()
            if (error?.code === 'OUT_OF_STOCK') this.loadProduct()
            const message = error?.message ? String(error.message) : '兑换失败，请稍后重试'
            wx.showModal({ title: '兑换失败', content: message, showCancel: false })
          })
      },
    })
  },
  onShareAppMessage() { const item: any = this.data.item || {}; return { title: item.name || '商品详情', path: `/pages/product-detail/product-detail?id=${item.id || ''}`, imageUrl: item.cover_url || item.coverUrl } },
  onShareTimeline() { const item: any = this.data.item || {}; return { title: item.name || '商品详情', query: `id=${item.id || ''}`, imageUrl: item.cover_url || item.coverUrl } },
})

function stripHtml(value: unknown) {
  return String(value || '').replace(/<[^>]*>/g, ' ').replace(/&nbsp;/gi, ' ').replace(/\s+/g, ' ').trim()
}

function successNoticeFor(productType: string, physicalNotice: string) {
  if (productType === 'METRO_COUPON') return '二维码券已发放，可前往兑换记录查看二维码'
  if (productType === 'BARCODE_COUPON') return '条形码券已发放，可前往兑换记录查看条形码'
  if (productType === 'COFFEE_COUPON') return '兑换券已发放，可前往兑换记录查看并复制兑换码'
  return physicalNotice
}

function parseDateTime(value: unknown) {
  const match = String(value || '').match(/^(\d{4})[-/](\d{2})[-/](\d{2})[ T](\d{2}):(\d{2})(?::(\d{2}))?/)
  if (!match) return NaN
  return new Date(Number(match[1]), Number(match[2]) - 1, Number(match[3]), Number(match[4]), Number(match[5]), Number(match[6] || 0)).getTime()
}

function formatCountdown(milliseconds: number) {
  const total = Math.max(0, Math.ceil(milliseconds / 1000))
  const days = Math.floor(total / 86400)
  const hours = Math.floor((total % 86400) / 3600)
  const minutes = Math.floor((total % 3600) / 60)
  const seconds = total % 60
  const clock = `${pad(hours)}:${pad(minutes)}:${pad(seconds)}`
  return days > 0 ? `距开兑 ${days}天 ${clock}` : `距开兑 ${clock}`
}

function pad(value: number) {
  return String(value).padStart(2, '0')
}
