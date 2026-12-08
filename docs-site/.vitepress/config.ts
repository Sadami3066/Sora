import { defineConfig } from 'vitepress'

const GITHUB = 'https://github.com/Sadami3066/Sora'

const enGuide = [
  { text: 'Getting Started', link: '/guide/getting-started' },
  { text: 'Android', link: '/guide/android' },
  { text: 'Desktop', link: '/guide/desktop' },
  { text: 'Sora & Groups', link: '/guide/orchestration' },
  { text: 'Memory v3', link: '/guide/memory' },
  { text: 'Self-Hosting Relay', link: '/guide/self-hosting-relay' },
]

const enPlugins = [
  { text: 'Overview', link: '/plugins/overview' },
  { text: 'Quick Start', link: '/plugins/quickstart' },
  { text: 'Manifest & Packaging', link: '/plugins/manifest-and-packaging' },
  { text: 'Runtime API', link: '/plugins/runtime-api' },
  { text: 'UI Extensions', link: '/plugins/ui-extensions' },
  { text: 'Testing & Signing', link: '/plugins/testing-and-signing' },
  { text: 'Publishing', link: '/plugins/publishing' },
]

const enArchitecture = [
  { text: 'Overview', link: '/architecture/overview' },
  { text: 'Tool Harness', link: '/architecture/tool-harness' },
  { text: 'Wire Protocol', link: '/architecture/protocol' },
  { text: 'Contributing', link: '/architecture/contributing' },
]

const zhGuide = [
  { text: '快速开始', link: '/zh/guide/getting-started' },
  { text: 'Android 客户端', link: '/zh/guide/android' },
  { text: '桌面端', link: '/zh/guide/desktop' },
  { text: 'Sora 与群组', link: '/zh/guide/orchestration' },
  { text: 'Memory v3 记忆', link: '/zh/guide/memory' },
  { text: '自部署中继', link: '/zh/guide/self-hosting-relay' },
]

const zhPlugins = [
  { text: '插件总览', link: '/zh/plugins/overview' },
  { text: '快速上手', link: '/zh/plugins/quickstart' },
  { text: '清单与打包', link: '/zh/plugins/manifest-and-packaging' },
  { text: '运行时 API', link: '/zh/plugins/runtime-api' },
  { text: 'UI 扩展', link: '/zh/plugins/ui-extensions' },
  { text: '测试与签名', link: '/zh/plugins/testing-and-signing' },
  { text: '发布到市场', link: '/zh/plugins/publishing' },
]

const zhArchitecture = [
  { text: '架构总览', link: '/zh/architecture/overview' },
  { text: '工具执行层', link: '/zh/architecture/tool-harness' },
  { text: '线协议', link: '/zh/architecture/protocol' },
  { text: '参与贡献', link: '/zh/architecture/contributing' },
]

const enSidebar = [
  { text: 'Overview', items: [{ text: 'Introduction', link: '/' }] },
  { text: 'User Guide', items: enGuide },
  { text: 'Plugin Development', items: enPlugins },
  { text: 'Architecture', items: enArchitecture },
]

const zhSidebar = [
  { text: '总览', items: [{ text: '简介', link: '/zh/' }] },
  { text: '用户指南', items: zhGuide },
  { text: '插件开发', items: zhPlugins },
  { text: '架构', items: zhArchitecture },
]

const enNav = [
  { text: 'Guide', link: '/guide/getting-started', activeMatch: '^/guide/' },
  { text: 'Plugins', link: '/plugins/overview', activeMatch: '^/plugins/' },
  { text: 'Architecture', link: '/architecture/overview', activeMatch: '^/architecture/' },
  { text: 'GitHub', link: GITHUB },
]

const zhNav = [
  { text: '用户指南', link: '/zh/guide/getting-started', activeMatch: '^/zh/guide/' },
  { text: '插件开发', link: '/zh/plugins/overview', activeMatch: '^/zh/plugins/' },
  { text: '架构', link: '/zh/architecture/overview', activeMatch: '^/zh/architecture/' },
  { text: 'GitHub', link: GITHUB },
]

const zhSearchTranslations = {
  button: {
    buttonText: '搜索',
    buttonAriaLabel: '搜索文档',
  },
  modal: {
    displayDetails: '显示详细列表',
    resetButtonTitle: '清除查询条件',
    backButtonTitle: '返回',
    noResultsText: '没有找到相关结果',
    footer: {
      selectText: '选择',
      navigateText: '切换',
      closeText: '关闭',
    },
  },
}

const description =
  'Sora puts an agent on every device you own: one memory, one entry point, and a group of Bots that share your phone, desktop and server. Android, desktop, CLI and an optional self-hosted Relay.'

const zhDescription =
  'Sora 把 Agent 装进你所有的设备：一个记忆，一个入口，一群各司其职的 Bot。手机、电脑、服务器连成一张网，可选自托管 Relay。'

export default defineConfig({
  base: '/Sora/',
  cleanUrls: true,
  lastUpdated: true,
  title: 'Sora',
  titleTemplate: ':title | Sora',
  description,
  head: [
    ['link', { rel: 'icon', type: 'image/webp', href: '/Sora/mascot.webp' }],
    ['meta', { name: 'theme-color', content: '#F2F6FB', media: '(prefers-color-scheme: light)' }],
    ['meta', { name: 'theme-color', content: '#070B18', media: '(prefers-color-scheme: dark)' }],
    ['meta', { property: 'og:type', content: 'website' }],
    ['meta', { property: 'og:title', content: 'Sora — an agent on every device you own' }],
    ['meta', { property: 'og:description', content: description }],
    ['meta', { property: 'og:image', content: 'https://sadami3066.github.io/Sora/og-cover.png' }],
    ['meta', { name: 'twitter:card', content: 'summary_large_image' }],
  ],
  themeConfig: {
    logo: '/mascot.webp',
    siteTitle: 'Sora',
    nav: enNav,
    sidebar: enSidebar,
    outline: { level: [2, 3], label: 'On this page' },
    socialLinks: [{ icon: 'github', link: GITHUB }],
    externalLinkIcon: true,
    lastUpdated: { text: 'Last updated' },
    docFooter: { prev: 'Previous page', next: 'Next page' },
    search: { provider: 'local' },
    footer: {
      message: 'Released under the Apache-2.0 License.',
      copyright: 'Copyright © 2026 Sora Contributors',
    },
  },
  locales: {
    root: { label: 'English', lang: 'en' },
    zh: {
      label: '简体中文',
      lang: 'zh-CN',
      link: '/zh/',
      title: 'Sora',
      description: zhDescription,
      themeConfig: {
        nav: zhNav,
        sidebar: zhSidebar,
        outline: { level: [2, 3], label: '本页内容' },
        lastUpdated: { text: '最后更新于' },
        docFooter: { prev: '上一页', next: '下一页' },
        search: { provider: 'local', options: { translations: zhSearchTranslations } },
        darkModeSwitchLabel: '外观',
        lightModeSwitchLabel: '外观',
        sidebarMenuLabel: '目录',
        returnToTopLabel: '回到顶部',
        langMenuLabel: '切换语言',
        externalLinkIcon: true,
        footer: {
          message: '基于 Apache-2.0 许可证发布。',
          copyright: 'Copyright © 2026 Sora Contributors',
        },
      },
    },
  },
})
