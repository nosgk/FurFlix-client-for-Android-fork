/* ==========================================================================
   FurFlix Official Website — Interactive Behavior & Live GitHub Release Sync
   ========================================================================== */

(() => {
  'use strict';

  const REPO = 'nosgk/FurFlix-client-for-Android-fork';
  const FALLBACK_RELEASE = {
    tag: 'v1.1.4',
    date: '2026-12-23',
    assetName: 'FurFlix-v1.1.4-arm64-v8a.apk',
    downloadUrl: `https://github.com/${REPO}/releases/download/v1.1.4/FurFlix-v1.1.4-arm64-v8a.apk`,
    releaseUrl: `https://github.com/${REPO}/releases/latest`,
    sizeText: '16.0 MB',
    sha256: '264e64222b995bf9a9cbb63444228686c9208d86cd3f96a17a53983270987476',
  };

  /* ------------------------------------------------------------------------
     Bilingual Dictionary (zh / en)
     ------------------------------------------------------------------------ */
  const I18N = {
    zh: {
      nav_features: '核心特性',
      nav_gallery: '实景预览',
      nav_specs: '技术规格',
      nav_install: '安装指南',
      nav_download: '下载 APK',
      hero_eyebrow: 'ANDROID 8.0+ · 开源社区增强分支',
      hero_title: '为 FurAffinity 重塑的原生安卓体验。',
      hero_lead:
        '以 Kotlin 2.5 与 Jetpack Compose 原生构建。融合 iOS 26 液态玻璃光学材质、Apple Books 级双语阅读器、端侧个性推荐与 5 引擎在线翻译——轻至 17 MB，零遥测追踪。',
      hero_cta_dl: '下载最新 APK',
      hero_cta_github: 'GitHub 仓库',
      hero_cta_guide: '安装与校验指南',
      meta_arch: 'arm64-v8a 正式签名',
      meta_sdk: 'Android 8.0+',
      metric_1_val: '~17 MB',
      metric_1_lbl: '精简签名安装包',
      metric_2_val: '0 遥测',
      metric_2_lbl: '无任何追踪与分析 SDK',
      metric_3_val: '4 语言',
      metric_3_lbl: '简中 / EN / RU / UK',

      tab_browse: '瀑布流',
      tab_detail: '双语详情',
      tab_reader: '阅读器',
      tab_search: '高级搜索',
      tab_profile: '画师主页',
      tab_glass: '液态玻璃',

      feat_kicker: 'DESIGNED FOR CRAFT',
      feat_title: '不止于搬运网页，而是重做每一个细节',
      feat_desc:
        '从 Android 13+ AGSL 着色器折射到 Apple Books 级文学排版，每一处交互都面向移动触控与大屏平板深度打磨。',

      ch1_num: 'CHAPTER 01 · 视觉与材质',
      ch1_title: 'iOS 26 液态玻璃与 Monet 动态取色',
      ch1_body:
        '采用实时 AGSL RuntimeShader 光学渲染管线，让悬浮顶底栏与胶囊控件呈现真实的曲面透镜折射、镜面高光与棱镜 RGB 色散。搭配 Material 3 Spec 2025 Monet 引擎与 8 款定制应用图标，随心切换气质。',
      ch1_p1_b: '4 套光学预设 × 实时预览工作室',
      ch1_p1_t: '：自由调节折射强度、背景模糊、边缘高光与着色浓度，立即所见即所得。',
      ch1_p2_b: 'Monet Spec 2025 与壁纸取色',
      ch1_p2_t: '：支持 9 种调色板算法，可直接从系统壁纸或个人收藏作品提取主题种子色。',
      ch1_p3_b: '4 种画廊视图形态',
      ch1_p3_t: '：瀑布流（真宽高比预占位零跳动）、网格、Twitter 时间流与列表，2–5 列自由切换。',
      gp_label: '实时材质预览 · 在下方切换预设与图标',
      gp_subtitle: 'AGSL 光学透镜折射 · Material 3',
      gp_preset_standard: '标准',
      gp_preset_clear: '通透',
      gp_preset_tinted: '着色',
      gp_preset_frosted: '磨砂',
      gp_icons_title: '8 款实装启动图标（点击预览）',

      ch2_num: 'CHAPTER 02 · 阅读与翻译',
      ch2_title: 'Apple Books 级阅读器，内置 5 引擎双语翻译',
      ch2_body:
        '无论是英文长篇小说还是带楼中楼讨论的插画详情，都无需切出应用。自研全屏文档阅读器内置霞鹜文楷，并与 5 引擎在线翻译系统无缝联动。',
      ch2_p1_b: '6 套阅读主题 × 5 种阅读模式',
      ch2_p1_t: '：单页翻页、双页中缝阴影对开、连续滚动、段落聚焦行引导、RSVP + Bionic 快读，完整支持 txt / docx / epub / pdf 等 9 种格式。',
      ch2_p2_b: '5 套内置在线翻译引擎',
      ch2_p2_t: '：默认 Microsoft Edge 免 Key 中国大陆直连，另含 Google 双端点、Azure 与任意 OpenAI 兼容接口。',
      ch2_p3_b: '楼中楼树形评论与分项双语',
      ch2_p3_t: '：标题、HTML 简介、标签、评论与画师简介独立控制原文 / 双语对照 / 仅译文，带树形连线与分支聚焦。',
      rd_mode_bi: '双语对照',
      rd_mode_orig: '仅原文',
      rd_mode_tr: '仅译文',
      rd_th_original: '原始',
      rd_th_quiet: '安静',
      rd_th_paper: '纸张',
      rd_th_bold: '醒目',
      rd_th_calm: '平静',
      rd_th_focus: '专注',

      ch3_num: 'CHAPTER 03 · 发现、媒体与网络',
      ch3_title: '端侧推荐、20 万离线标签与无感网络栈',
      ch3_body:
        '把复杂留在底层：Cloudflare 静默验证、Android 14+ HTTP/3 引擎与本地兴趣画像协同工作，让每一次搜索、翻页与离线下载都干脆利落。',
      ch3_p1_b: 'Lucene 搜索与双向 URL 同步',
      ch3_p1_t: '：内置 20 万+ 离线标签毫秒级补全，支持 !tag 排除与单关键词计数，粘贴 FA 链接自动还原筛选状态。',
      ch3_p2_b: '端侧「为你推荐」与全能媒体',
      ch3_p2_t: '：本地画像推荐零数据上传；内置智能漫画瀑布流、Ruffle 0.8.0 Flash 引擎与 Media3 变速不变调音频播放器。',
      ch3_p3_b: '专业下载队列与无损元数据',
      ch3_p3_t: '：串行队列实时网速显示、自定义命名模板、无损 EXIF 写入、长按多选批量收藏 / 下载与 JSON 配置备份。',

      gal_kicker: 'INTERFACE GALLERY',
      gal_title: '六大核心界面实景',
      gal_desc: '点击任意截图即可放大查看高分辨率界面细节，支持键盘左右方向键切换。',
      gal_1_t: '瀑布流浏览 & 为你推荐',
      gal_1_d: '真宽高比零跳动瀑布流、本地画像筛选与 iOS 26 液态玻璃悬浮栏。',
      gal_2_t: '作品详情 & 楼中楼双语',
      gal_2_d: '标题 / 标签 / 评论双语对照，完整树形回复连线与下载状态反馈。',
      gal_3_t: 'Apple Books 风格阅读器',
      gal_3_d: '内置霞鹜文楷字体、6 套主题、行引导段落聚焦与阅读器内即时双语。',
      gal_4_t: 'Lucene 高级搜索',
      gal_4_d: '20 万+ 离线标签毫秒补全、!tag 排除胶囊与 FA 搜索 URL 双向同步。',
      gal_5_t: '画师主页 & 树状文件夹',
      gal_5_d: '实景封面横幅、双语个人简介、委托状态标识与两级文件夹原位浏览。',
      gal_6_t: '液态玻璃 & Monet 工作室',
      gal_6_d: '实时 AGSL 光学参数调节、Spec 2025 动态配色与 8 款定制应用图标。',

      spec_kicker: 'ENGINEERING & PRIVACY',
      spec_title: '现代工程规格与隐私承诺',
      spec_desc: '紧跟 Android 最新工具链演进，同时坚持零遥测、固定密钥签名与可复现构建。',
      sp_k1: '语言与构建',
      sp_k2: '界面与材质',
      sp_k3: '网络与抓取',
      sp_k4: '媒体与阅读',
      sp_k5: '存储与性能',
      sp_k6: '兼容范围',
      priv_badge: 'PRIVACY AUDITED · ZERO TELEMETRY',
      priv_title: '零遥测、零追踪、纯本地画像',
      priv_body:
        '应用未集成任何统计分析、崩溃上报或广告追踪 SDK。所有推荐画像、浏览历史与收藏记录均仅存储于你的设备本地数据库。',
      priv_l1: '✓ 网络流量仅直连 furaffinity.net（及你主动启用的翻译服务）',
      priv_l2: '✓ 固定 PKCS12 证书签名，GitHub Actions 每次发布公开证书指纹',
      priv_l3: '✓ 开源代码完全透明，随时支持独立审计与自行编译',

      dl_kicker: 'GET FURFLIX',
      dl_title: '立即获取 FurFlix 安卓版',
      dl_sub: '单包仅约 17 MB，支持覆盖安装平滑升级。每次正式发布均附带 SHA-256 校验文件。',
      dl_btn_primary: '直接下载 APK',
      dl_btn_all: '全部发行版本',
      dl_btn_guide: '安装教程',
      dl_sha_label: 'APK SHA-256 校验值',
      dl_copy: '复制',
      dl_copied: '已复制',
      dl_kv_ver: '当前版本',
      dl_kv_size: '安装包体积',
      dl_kv_date: '发布日期',
      dl_kv_abi: '目标架构',

      foot_repo: 'GitHub 源码',
      foot_releases: '历史版本',
      foot_guide: '安装指南',
      foot_changelog: '更新日志',
      foot_upstream: '上游项目',
      foot_disclaimer:
        'FurFlix 社区分支为独立维护的第三方开源客户端，与上游原作者的捐赠渠道或社交账号无关，亦与 FurAffinity 及 IMVU Inc. 无任何官方隶属关系。请在 FurAffinity 服务条款允许的范围内使用。',

      // android.html strings
      guide_eyebrow: 'INSTALLATION & VERIFICATION',
      guide_title: '下载、校验与安装 FurFlix APK',
      guide_lead: '适用于 Android 8.0 (API 26) 及以上设备，所有正式版均采用固定证书签名，更新时可直接覆盖安装并保留全部数据与偏好设置。',
      g_s1_t: '下载 arm64-v8a 安装包',
      g_s1_d: '点击下方按钮直接获取最新正式版 APK（约 17 MB），也可在 GitHub Releases 页面同步下载对应的 .sha256 校验文件。',
      g_s2_t: '允许安装未知来源应用',
      g_s2_d: '在手机文件管理器或浏览器中点击已下载的 APK。如系统首次提示安装权限，请按屏幕指引授予当前浏览器或文件管理器权限。',
      g_s3_t: '安装或无缝覆盖升级',
      g_s3_d: '首次使用点击「安装」；若已安装本分支旧版本，直接点击「更新」即可保留登录态、缓存、主题与阅读进度。',
      g_verify_t: '可选：验证安装包 SHA-256 完整性',
      g_verify_d: '在电脑终端或 Termux 中运行以下命令，核对输出是否与发行说明中的哈希一致：',
      g_back_home: '← 返回 FurFlix 官网首页',
    },
    en: {
      nav_features: 'Features',
      nav_gallery: 'Screenshots',
      nav_specs: 'Tech Stack',
      nav_install: 'Install Guide',
      nav_download: 'Download APK',
      hero_eyebrow: 'ANDROID 8.0+ · COMMUNITY ENHANCED FORK',
      hero_title: 'FurAffinity for Android, thoughtfully re-engineered.',
      hero_lead:
        'Built natively with Kotlin 2.5 and Jetpack Compose. Featuring iOS 26-inspired Liquid Glass optics, an Apple Books-grade bilingual reader, on-device recommendations, and 5-provider translation — in a ~17 MB zero-telemetry APK.',
      hero_cta_dl: 'Download Latest APK',
      hero_cta_github: 'GitHub Repository',
      hero_cta_guide: 'Install & Verify Guide',
      meta_arch: 'Signed arm64-v8a Release',
      meta_sdk: 'Android 8.0+',
      metric_1_val: '~17 MB',
      metric_1_lbl: 'Lean Signed APK',
      metric_2_val: '0 Telemetry',
      metric_2_lbl: 'No Analytics or Trackers',
      metric_3_val: '4 Locales',
      metric_3_lbl: 'EN / RU / UK / zh-CN',

      tab_browse: 'Masonry',
      tab_detail: 'Bilingual',
      tab_reader: 'Reader',
      tab_search: 'Search',
      tab_profile: 'Artist',
      tab_glass: 'Liquid Glass',

      feat_kicker: 'DESIGNED FOR CRAFT',
      feat_title: 'Not a web wrapper — engineered down to every pixel',
      feat_desc:
        'From real Android 13+ AGSL shader refraction to serene long-form typography, every screen is crafted for phones and wide-screen tablets alike.',

      ch1_num: 'CHAPTER 01 · VISUALS & MATERIALS',
      ch1_title: 'iOS 26 Liquid Glass & Monet Dynamic Color',
      ch1_body:
        'Real-time AGSL RuntimeShader optics bring subtle lens refraction, directional rim highlights, and RGB prism dispersion to floating bars and controls — paired with Material 3 Spec 2025 dynamic palettes and 8 switchable app icons.',
      ch1_p1_b: '4 Optical Presets & Live Studio',
      ch1_p1_t: ': fine-tune refraction strength, backdrop blur, specular rim, and tint over live preview backdrops.',
      ch1_p2_b: 'Monet Spec 2025 & Wallpaper Seeds',
      ch1_p2_t: ': 9 tonal palette styles extracting dynamic color from system wallpaper or your favorite artworks.',
      ch1_p3_b: '4 Gallery View Modes',
      ch1_p3_t: ': true-ratio Masonry (zero layout shift), Grid, Twitter timeline, and List with 2–5 adjustable columns.',
      gp_label: 'LIVE MATERIAL PREVIEW · TRY PRESETS & APP ICONS',
      gp_subtitle: 'AGSL Lens Refraction · Material 3',
      gp_preset_standard: 'Standard',
      gp_preset_clear: 'Clear',
      gp_preset_tinted: 'Tinted',
      gp_preset_frosted: 'Frosted',
      gp_icons_title: '8 Bundled Launcher Icons (Click to Preview)',

      ch2_num: 'CHAPTER 02 · READING & TRANSLATION',
      ch2_title: 'Apple Books-Style Reader & 5-Provider Translation',
      ch2_body:
        'Read stories, PDFs, comics, and threaded artist discussions without ever leaving the app. Our custom fullscreen reader pairs serene editorial themes with instant bilingual translation.',
      ch2_p1_b: '6 Reading Themes × 5 Modes',
      ch2_p1_t: ': Single Page, Double-Page Spread, Scroll, Line Guide focus, and RSVP+Bionic speed read across 9 document formats (txt, docx, epub, pdf, and more).',
      ch2_p2_b: '5 Built-in Translation Engines',
      ch2_p2_t: ': keyless Microsoft Edge by default, dual Google endpoints, Azure Translator, and OpenAI-compatible APIs.',
      ch2_p3_b: 'Threaded Comments & Granular Bilingual Mode',
      ch2_p3_t: ': independently toggle Original, Bilingual, or Translated-only for titles, HTML descriptions, tags, bios, and nested comment trees.',
      rd_mode_bi: 'Bilingual',
      rd_mode_orig: 'Original',
      rd_mode_tr: 'Translated',
      rd_th_original: 'Original',
      rd_th_quiet: 'Quiet',
      rd_th_paper: 'Paper',
      rd_th_bold: 'Bold',
      rd_th_calm: 'Calm',
      rd_th_focus: 'Focus',

      ch3_num: 'CHAPTER 03 · DISCOVERY, MEDIA & NETWORK',
      ch3_title: 'Local Recommendations, 200K+ Offline Tags & HTTP/3',
      ch3_body:
        'Complexity stays invisible: silent Cloudflare verification, Android 14+ HTTP/3 HttpEngine, and on-device discovery keep every tap effortless.',
      ch3_p1_b: 'Lucene Search & Two-Way URL Sync',
      ch3_p1_t: ': 200K+ Brotli-compressed offline tags, tap-to-exclude !tag chips, per-keyword counts, and exact FA search URL synchronization.',
      ch3_p2_b: 'On-Device For You & All-Format Media',
      ch3_p2_t: ': local preference analytics with zero cloud upload; smart comic waterfall reader, Ruffle 0.8.0 Flash, and Media3 pitch-preserving audio.',
      ch3_p3_b: 'Reliable Download Pipeline',
      ch3_p3_t: ': live speed & progress queue, custom filename templates, lossless EXIF metadata writer, batch multi-select, and JSON backup.',

      gal_kicker: 'INTERFACE GALLERY',
      gal_title: 'Six Key Screens, Up Close',
      gal_desc: 'Click any screenshot to inspect at full resolution. Use Left / Right arrow keys to browse.',
      gal_1_t: 'Masonry Feed & For You',
      gal_1_d: 'Zero-jump aspect-ratio masonry, on-device discovery filters, and floating Liquid Glass bars.',
      gal_2_t: 'Artwork Detail & Threaded Comments',
      gal_2_d: 'Bilingual titles, tags, and tree-connected nested replies with live download state.',
      gal_3_t: 'Apple Books-Style Reader',
      gal_3_d: 'Bundled LXGW WenKai font, 6 curated themes, Line Guide focus, and in-reader translation.',
      gal_4_t: 'Lucene Advanced Search',
      gal_4_d: '200K+ offline tag autocomplete, !tag exclusion chips, and bidirectional FA URL sync.',
      gal_5_t: 'Artist Profile & Folders',
      gal_5_d: 'Full profile banners, bilingual bios, commission badges, and in-place gallery folder browsing.',
      gal_6_t: 'Liquid Glass & Monet Studio',
      gal_6_d: 'Interactive AGSL refraction sliders, Material 3 Spec 2025 palettes, and 8 app icons.',

      spec_kicker: 'ENGINEERING & PRIVACY',
      spec_title: 'Modern Android Stack & Privacy Audit',
      spec_desc: 'Up to date with the latest Android toolchain while preserving zero telemetry and consistent release signing.',
      sp_k1: 'Language & Build',
      sp_k2: 'UI & Materials',
      sp_k3: 'Network & Parsing',
      sp_k4: 'Media & Reader',
      sp_k5: 'Storage & Perf',
      sp_k6: 'Compatibility',
      priv_badge: 'PRIVACY AUDITED · ZERO TELEMETRY',
      priv_title: 'Zero Trackers, 100% On-Device Data',
      priv_body:
        'FurFlix bundles zero analytics, crash reporters, or third-party tracking SDKs. Viewing history, favorites, and recommendation profiles stay strictly on your device.',
      priv_l1: '✓ Network requests go solely to furaffinity.net (plus opt-in translation providers)',
      priv_l2: '✓ Consistent PKCS12 release signing with public certificate fingerprints in CI logs',
      priv_l3: '✓ Open source and auditable — build it yourself or verify official SHA-256 checksums',

      dl_kicker: 'GET FURFLIX',
      dl_title: 'Install FurFlix for Android',
      dl_sub: 'Compact ~17 MB signed release APK with seamless in-place updates and published SHA-256 verification.',
      dl_btn_primary: 'Download APK Directly',
      dl_btn_all: 'All Releases',
      dl_btn_guide: 'Install Guide',
      dl_sha_label: 'APK SHA-256 CHECKSUM',
      dl_copy: 'Copy',
      dl_copied: 'Copied',
      dl_kv_ver: 'Latest Version',
      dl_kv_size: 'APK Size',
      dl_kv_date: 'Published',
      dl_kv_abi: 'Architecture',

      foot_repo: 'GitHub Source',
      foot_releases: 'Releases',
      foot_guide: 'Install Guide',
      foot_changelog: 'Changelog',
      foot_upstream: 'Upstream',
      foot_disclaimer:
        'This community fork is an independent open-source client, unrelated to upstream donation channels or personal accounts, and not affiliated with FurAffinity or IMVU Inc.',

      guide_eyebrow: 'INSTALLATION & VERIFICATION',
      guide_title: 'Install or Update FurFlix APK',
      guide_lead: 'For Android 8.0 (API 26) and later. Every official release uses a consistent signing certificate so updates install cleanly right over previous versions.',
      g_s1_t: 'Download the arm64-v8a APK',
      g_s1_d: 'Grab the latest signed release APK (~17 MB) using the button below, along with its matching .sha256 file on GitHub Releases if you want to verify integrity.',
      g_s2_t: 'Allow Unknown Sources',
      g_s2_d: 'Open the downloaded .apk file on your phone. If Android prompts for install permission for your browser or file manager, grant it on screen.',
      g_s3_t: 'Install or Upgrade In-Place',
      g_s3_d: 'Tap Install on a fresh setup, or Update if FurFlix is already installed — your login session, downloads, themes, and reading progress stay intact.',
      g_verify_t: 'Optional: Verify SHA-256 Checksum',
      g_verify_d: 'Run this command in your terminal or Termux and confirm the digest matches the release checksum:',
      g_back_home: '← Back to FurFlix Home',
    },
  };

  /* ------------------------------------------------------------------------
     Theme & Language Persistence
     ------------------------------------------------------------------------ */
  const root = document.documentElement;
  let currentLang = localStorage.getItem('furflix_lang') || 'zh';
  if (!I18N[currentLang]) currentLang = 'zh';

  const savedTheme = localStorage.getItem('furflix_theme');
  const initialTheme = savedTheme || 'dark';
  root.setAttribute('data-theme', initialTheme);

  function applyLanguage(lang) {
    currentLang = I18N[lang] ? lang : 'zh';
    localStorage.setItem('furflix_lang', currentLang);
    root.lang = currentLang === 'zh' ? 'zh-CN' : 'en';
    const dict = I18N[currentLang];
    document.querySelectorAll('[data-i18n]').forEach((el) => {
      const key = el.getAttribute('data-i18n');
      if (dict[key] !== undefined) el.textContent = dict[key];
    });
    const langBtn = document.getElementById('lang-toggle');
    if (langBtn) langBtn.textContent = currentLang === 'zh' ? 'EN' : '中文';
  }

  function updateThemeButton() {
    const btn = document.getElementById('theme-toggle');
    if (!btn) return;
    const isLight = root.getAttribute('data-theme') === 'light';
    btn.setAttribute('aria-label', isLight ? 'Switch to dark mode' : 'Switch to light mode');
    btn.innerHTML = isLight
      ? '<svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round"><path d="M21 12.79A9 9 0 1 1 11.21 3 7 7 0 0 0 21 12.79z"/></svg>'
      : '<svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round"><circle cx="12" cy="12" r="4"/><path d="M12 2v2m0 16v2M4.93 4.93l1.41 1.41m11.32 11.32l1.41 1.41M2 12h2m16 0h2M4.93 19.07l1.41-1.41m11.32-11.32l1.41-1.41"/></svg>';
  }

  const themeToggle = document.getElementById('theme-toggle');
  if (themeToggle) {
    updateThemeButton();
    themeToggle.addEventListener('click', () => {
      const next = root.getAttribute('data-theme') === 'light' ? 'dark' : 'light';
      root.setAttribute('data-theme', next);
      localStorage.setItem('furflix_theme', next);
      updateThemeButton();
    });
  }

  const langToggle = document.getElementById('lang-toggle');
  if (langToggle) {
    langToggle.addEventListener('click', () => {
      applyLanguage(currentLang === 'zh' ? 'en' : 'zh');
    });
  }

  applyLanguage(currentLang);

  /* ------------------------------------------------------------------------
     Hero Interactive Phone Switcher + Gentle Tilt
     ------------------------------------------------------------------------ */
  const screenTabs = Array.from(document.querySelectorAll('.screen-tab'));
  const phoneImgs = Array.from(document.querySelectorAll('.phone-viewport img'));
  let activeScreenIdx = 0;
  let autoTimer = null;

  function selectHeroScreen(idx) {
    if (!phoneImgs.length) return;
    activeScreenIdx = ((idx % phoneImgs.length) + phoneImgs.length) % phoneImgs.length;
    phoneImgs.forEach((img, i) => img.classList.toggle('is-active', i === activeScreenIdx));
    screenTabs.forEach((tab, i) => {
      const on = i === activeScreenIdx;
      tab.classList.toggle('is-active', on);
      tab.setAttribute('aria-selected', on ? 'true' : 'false');
    });
  }

  screenTabs.forEach((tab, i) => {
    tab.addEventListener('click', () => {
      selectHeroScreen(i);
      stopAutoRotate();
    });
  });

  function startAutoRotate() {
    if (!phoneImgs.length || window.matchMedia('(prefers-reduced-motion: reduce)').matches) return;
    stopAutoRotate();
    autoTimer = window.setInterval(() => selectHeroScreen(activeScreenIdx + 1), 5200);
  }
  function stopAutoRotate() {
    if (autoTimer) {
      clearInterval(autoTimer);
      autoTimer = null;
    }
  }

  const chassis = document.getElementById('hero-phone-chassis');
  if (chassis) {
    chassis.addEventListener('mouseenter', stopAutoRotate);
    chassis.addEventListener('mouseleave', () => {
      chassis.style.transform = '';
      startAutoRotate();
    });
    chassis.addEventListener('mousemove', (e) => {
      if (window.matchMedia('(prefers-reduced-motion: reduce)').matches) return;
      const r = chassis.getBoundingClientRect();
      const dx = (e.clientX - r.left) / r.width - 0.5;
      const dy = (e.clientY - r.top) / r.height - 0.5;
      chassis.style.transform = `rotateY(${(dx * 10).toFixed(2)}deg) rotateX(${(-dy * 8).toFixed(2)}deg)`;
    });
    startAutoRotate();
  }

  /* ------------------------------------------------------------------------
     Chapter 01: Interactive Liquid Glass Presets & 8 App Icons
     ------------------------------------------------------------------------ */
  const GLASS_PRESETS = {
    standard: { blur: '16px', alpha: '0.42', sat: '175%', rim: '0.32', meta: '折射 65% · 模糊 52%' },
    clear: { blur: '10px', alpha: '0.24', sat: '210%', rim: '0.46', meta: '折射 82% · 模糊 34%' },
    tinted: { blur: '18px', alpha: '0.52', sat: '195%', rim: '0.38', meta: '折射 70% · 着色 60%' },
    frosted: { blur: '28px', alpha: '0.62', sat: '150%', rim: '0.26', meta: '折射 45% · 模糊 88%' },
  };

  const gpCard = document.getElementById('gp-lens-card');
  const gpMeta = document.getElementById('gp-preset-meta');
  document.querySelectorAll('.preset-btn').forEach((btn) => {
    btn.addEventListener('click', () => {
      const key = btn.getAttribute('data-preset');
      const spec = GLASS_PRESETS[key];
      if (!spec || !gpCard) return;
      document.querySelectorAll('.preset-btn').forEach((b) => b.classList.toggle('is-active', b === btn));
      gpCard.style.setProperty('--lg-blur', spec.blur);
      gpCard.style.setProperty('--lg-alpha', spec.alpha);
      gpCard.style.setProperty('--lg-sat', spec.sat);
      gpCard.style.setProperty('--lg-rim', spec.rim);
      if (gpMeta) gpMeta.textContent = spec.meta;
    });
  });

  const gpDockIcon = document.getElementById('gp-dock-icon');
  const gpIconName = document.getElementById('gp-icon-name');
  document.querySelectorAll('.icon-choice').forEach((btn) => {
    btn.addEventListener('click', () => {
      const src = btn.getAttribute('data-src');
      const label = btn.getAttribute('data-label');
      document.querySelectorAll('.icon-choice').forEach((b) => b.classList.toggle('is-active', b === btn));
      if (gpDockIcon && src) gpDockIcon.src = src;
      if (gpIconName && label) gpIconName.textContent = label;
    });
  });

  /* ------------------------------------------------------------------------
     Chapter 02: Interactive Apple Books 6-Theme Reader Playground
     (Exact palettes from DocumentReaderModes.kt)
     ------------------------------------------------------------------------ */
  const READER_THEMES = {
    original: { bg: '#FFFFFF', surface: '#F5F5F7', text: '#1C1C1E', sec: '#6E6E73', divider: '#E5E5EA', accent: '#007AFF' },
    quiet: { bg: '#2C2C2E', surface: '#222224', text: '#E5E5EA', sec: '#98989D', divider: '#3A3A3C', accent: '#64D2FF' },
    paper: { bg: '#F6EFE2', surface: '#ECE2CE', text: '#332A20', sec: '#7B6B58', divider: '#DCD0B8', accent: '#A66324' },
    bold: { bg: '#FDFDFB', surface: '#F1F1ED', text: '#000000', sec: '#48484A', divider: '#D6D6D2', accent: '#1C1C1E' },
    calm: { bg: '#E7E2D8', surface: '#DBD5C9', text: '#2E2A24', sec: '#6B645A', divider: '#C8C0B2', accent: '#7C5936' },
    focus: { bg: '#0A0A0C', surface: '#16161A', text: '#E4E4E8', sec: '#8E8E93', divider: '#28282D', accent: '#0A84FF' },
  };

  const readerBox = document.getElementById('reader-demo');
  document.querySelectorAll('.rd-swatch').forEach((btn) => {
    btn.addEventListener('click', () => {
      const key = btn.getAttribute('data-rd-theme');
      const t = READER_THEMES[key];
      if (!t || !readerBox) return;
      document.querySelectorAll('.rd-swatch').forEach((b) => b.classList.toggle('is-active', b === btn));
      readerBox.style.setProperty('--rd-bg', t.bg);
      readerBox.style.setProperty('--rd-surface', t.surface);
      readerBox.style.setProperty('--rd-text', t.text);
      readerBox.style.setProperty('--rd-sec', t.sec);
      readerBox.style.setProperty('--rd-divider', t.divider);
      readerBox.style.setProperty('--rd-accent', t.accent);
    });
  });

  document.querySelectorAll('.rd-mode-btn').forEach((btn) => {
    btn.addEventListener('click', () => {
      const mode = btn.getAttribute('data-rd-mode');
      document.querySelectorAll('.rd-mode-btn').forEach((b) => b.classList.toggle('is-active', b === btn));
      const en = document.getElementById('rd-sample-en');
      const zh = document.getElementById('rd-sample-zh');
      if (!en || !zh) return;
      en.classList.toggle('is-hidden', mode === 'translated');
      zh.classList.toggle('is-hidden', mode === 'original');
    });
  });

  /* ------------------------------------------------------------------------
     Screenshot Lightbox
     ------------------------------------------------------------------------ */
  const LIGHTBOX_ITEMS = [
    { src: 'screenshots/browse.png', zh: '瀑布流浏览 & 为你推荐（iOS 26 液态玻璃）', en: 'Masonry Feed & For You (iOS 26 Liquid Glass)' },
    { src: 'screenshots/detail.png', zh: '作品详情 · 5 引擎双语翻译 & 楼中楼评论', en: 'Artwork Detail · Bilingual Translation & Threaded Comments' },
    { src: 'screenshots/reader.png', zh: 'Apple Books 风格文档阅读器 · 霞鹜文楷 & 行引导', en: 'Apple Books-Style Reader · LXGW WenKai & Line Guide' },
    { src: 'screenshots/search.png', zh: 'Lucene 高级搜索 · 20 万离线标签 & !tag 排除', en: 'Lucene Search · 200K+ Offline Tags & !tag Exclusion' },
    { src: 'screenshots/userprofile.png', zh: '画师主页 · 封面横幅、双语简介与树状文件夹', en: 'Artist Profile · Banners, Bilingual Bio & Folders' },
    { src: 'screenshots/liquidglass.png', zh: 'iOS 26 液态玻璃工作室 & Monet 动态配色', en: 'iOS 26 Liquid Glass Studio & Monet Dynamic Color' },
  ];

  const lightbox = document.getElementById('lightbox');
  const lbImg = document.getElementById('lb-img');
  const lbCap = document.getElementById('lb-caption');
  let lbIndex = 0;

  function showLightbox(index) {
    if (!lightbox || !lbImg) return;
    lbIndex = ((index % LIGHTBOX_ITEMS.length) + LIGHTBOX_ITEMS.length) % LIGHTBOX_ITEMS.length;
    const item = LIGHTBOX_ITEMS[lbIndex];
    lbImg.src = item.src;
    lbImg.alt = item[currentLang] || item.zh;
    if (lbCap) lbCap.textContent = item[currentLang] || item.zh;
    lightbox.classList.add('is-open');
    lightbox.setAttribute('aria-hidden', 'false');
    document.body.style.overflow = 'hidden';
  }

  function closeLightbox() {
    if (!lightbox) return;
    lightbox.classList.remove('is-open');
    lightbox.setAttribute('aria-hidden', 'true');
    document.body.style.overflow = '';
  }

  document.querySelectorAll('[data-lightbox-index]').forEach((el) => {
    el.addEventListener('click', () => {
      const idx = parseInt(el.getAttribute('data-lightbox-index'), 10);
      if (!Number.isNaN(idx)) showLightbox(idx);
    });
  });

  const heroViewport = document.getElementById('hero-phone-viewport');
  if (heroViewport) {
    heroViewport.addEventListener('click', () => showLightbox(activeScreenIdx));
  }

  const lbClose = document.getElementById('lb-close');
  const lbPrev = document.getElementById('lb-prev');
  const lbNext = document.getElementById('lb-next');
  if (lbClose) lbClose.addEventListener('click', closeLightbox);
  if (lbPrev) lbPrev.addEventListener('click', () => showLightbox(lbIndex - 1));
  if (lbNext) lbNext.addEventListener('click', () => showLightbox(lbIndex + 1));
  if (lightbox) {
    lightbox.addEventListener('click', (e) => {
      if (e.target === lightbox) closeLightbox();
    });
    document.addEventListener('keydown', (e) => {
      if (!lightbox.classList.contains('is-open')) return;
      if (e.key === 'Escape') closeLightbox();
      if (e.key === 'ArrowLeft') showLightbox(lbIndex - 1);
      if (e.key === 'ArrowRight') showLightbox(lbIndex + 1);
    });
  }

  /* ------------------------------------------------------------------------
     Live GitHub Release Sync & One-Click SHA-256 Copy
     ------------------------------------------------------------------------ */
  function applyReleaseData(info) {
    document.querySelectorAll('[data-release-version]').forEach((el) => {
      el.textContent = info.tag;
    });
    document.querySelectorAll('[data-release-size]').forEach((el) => {
      el.textContent = info.sizeText;
    });
    document.querySelectorAll('[data-release-date]').forEach((el) => {
      el.textContent = info.date;
    });
    document.querySelectorAll('[data-release-apk-link]').forEach((el) => {
      el.setAttribute('href', info.downloadUrl);
    });
    document.querySelectorAll('[data-release-sha]').forEach((el) => {
      el.textContent = info.sha256;
    });
    document.querySelectorAll('[data-release-filename]').forEach((el) => {
      el.textContent = info.assetName;
    });
  }

  applyReleaseData(FALLBACK_RELEASE);

  fetch(`https://api.github.com/repos/${REPO}/releases/latest`, {
    headers: { Accept: 'application/vnd.github+json' },
  })
    .then((res) => (res.ok ? res.json() : null))
    .then((data) => {
      if (!data || !data.tag_name) return;
      const assets = Array.isArray(data.assets) ? data.assets : [];
      const apk = assets.find((a) => a.name && a.name.endsWith('.apk'));
      const shaMatch = (data.body || '').match(/`([a-f0-9]{64})`/i);
      const digest =
        (apk && apk.digest && apk.digest.replace(/^sha256:/i, '')) ||
        (shaMatch && shaMatch[1]) ||
        FALLBACK_RELEASE.sha256;
      const sizeMb = apk && apk.size ? `${(apk.size / (1024 * 1024)).toFixed(1)} MB` : FALLBACK_RELEASE.sizeText;
      const published = data.published_at ? data.published_at.slice(0, 10) : FALLBACK_RELEASE.date;

      applyReleaseData({
        tag: data.tag_name,
        date: published,
        assetName: apk ? apk.name : FALLBACK_RELEASE.assetName,
        downloadUrl: apk ? apk.browser_download_url : data.html_url || FALLBACK_RELEASE.releaseUrl,
        releaseUrl: data.html_url || FALLBACK_RELEASE.releaseUrl,
        sizeText: sizeMb,
        sha256: digest,
      });
    })
    .catch(() => {
      /* Offline or rate-limited — fallback v1.1.4 metadata already applied */
    });

  const copyBtn = document.getElementById('copy-sha-btn');
  if (copyBtn) {
    copyBtn.addEventListener('click', async () => {
      const shaEl = document.querySelector('[data-release-sha]');
      const text = shaEl ? shaEl.textContent.trim() : FALLBACK_RELEASE.sha256;
      try {
        await navigator.clipboard.writeText(text);
        copyBtn.textContent = I18N[currentLang].dl_copied;
        window.setTimeout(() => {
          copyBtn.textContent = I18N[currentLang].dl_copy;
        }, 1800);
      } catch {
        /* Clipboard unavailable */
      }
    });
  }

  /* ------------------------------------------------------------------------
     Scroll Reveal Observer
     ------------------------------------------------------------------------ */
  const reveals = document.querySelectorAll('.reveal');
  if ('IntersectionObserver' in window && !window.matchMedia('(prefers-reduced-motion: reduce)').matches) {
    const io = new IntersectionObserver(
      (entries) => {
        entries.forEach((entry) => {
          if (entry.isIntersecting) {
            entry.target.classList.add('is-visible');
            io.unobserve(entry.target);
          }
        });
      },
      { threshold: 0.08, rootMargin: '0px 0px -32px 0px' }
    );
    reveals.forEach((el) => io.observe(el));
  } else {
    reveals.forEach((el) => el.classList.add('is-visible'));
  }
})();
