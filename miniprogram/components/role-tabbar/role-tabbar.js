// components/role-tabbar 悬浮胶囊式底部导航（中间凸起圆钮 = 更多）
const auth = require('../../utils/auth')

Component({
  properties: {
    // 手动指定当前项，一般留空，组件按页面路由自动推断
    current: { type: String, value: '' }
  },

  data: {
    tabs: [],
    active: '',
    color: '#2BA471',
    show: true
  },

  lifetimes: {
    attached() {
      this.refresh()
    }
  },

  pageLifetimes: {
    show() {
      this.refresh()
    }
  },

  methods: {
    refresh() {
      const role = auth.getRole()
      const meta = auth.getRoleMeta(role)
      const tabs = auth.getTabs(role)
      let active = this.data.current

      // 按当前页面路由反查所属 tab，兼容同一页面被多个角色复用
      if (!active) {
        const pages = getCurrentPages()
        const cur = pages[pages.length - 1]
        const route = cur && cur.route ? cur.route : ''
        for (let i = 0; i < tabs.length; i++) {
          const url = tabs[i].url || ''
          if (url && url.replace(/^\//, '') === route) {
            active = tabs[i].key
            break
          }
        }
      }

      // 当前页不属于本角色导航项时隐藏整条底栏
      this.setData({ tabs, active, color: meta.color, show: !!active })
    },

    onTap(e) {
      const key = e.currentTarget.dataset.key
      const url = e.currentTarget.dataset.url
      const mode = e.currentTarget.dataset.mode
      if (!url || key === this.data.active) return
      if (mode === 'navigate') {
        wx.navigateTo({
          url,
          fail() {
            wx.reLaunch({ url })
          }
        })
      } else {
        wx.reLaunch({ url })
      }
    },

    // 中间圆钮：更多功能
    onMore() {
      const list = auth.getMore()
      if (!list.length) return
      wx.showActionSheet({
        itemList: list.map((i) => i.label),
        success: (res) => {
          const item = list[res.tapIndex]
          if (!item) return
          if (item.action === 'login') {
            auth.toLogin('more')
            return
          }
          if (item.action === 'logout') {
            auth.logout()
            return
          }
          if (!item.route) return
          if (item.mode === 'reLaunch') {
            wx.reLaunch({ url: item.route })
          } else {
            wx.navigateTo({
              url: item.route,
              fail() {
                wx.reLaunch({ url: item.route })
              }
            })
          }
        }
      })
    }
  }
})
