// Every word on the page, in both languages. A copy change is an edit to this file only.
// The file name in the route section is an example of what the organizer does, not a real download.
window.AUREL_CONTENT = {
  en: {
    title: 'Aurel Server: a home media server on your Android phone',
    description: 'Jellyfin and Transmission run natively on one Android phone or TV box. No root, no containers, no cloud account.',
    nav: { download: 'Download', how: 'How it works', services: 'Services', lang: 'العربية' },
    hero: {
      eyebrow: 'Home media server · Android ARM64',
      h1a: 'Your phone is',
      h1b: 'the',
      serif: 'server',
      sub: 'Jellyfin and Transmission run natively on one Android phone or TV box. No root, no containers, no cloud account.',
      cta: 'Download the APK',
      cta2: 'See how it works',
      note: 'Beta · about 150 MB, the Jellyfin runtime is inside',
    },
    status: {
      title: 'Server',
      state: 'Running',
      jellyfin: 'Jellyfin',
      transmission: 'Transmission',
      address: 'Address on this Wi-Fi',
      active: 'Downloading',
    },
    route: {
      eyebrow: 'From link to library',
      title: 'One file, four stops',
      readout: 'Downloaded',
      steps: [
        { k: '01', title: 'Add', body: 'Paste a magnet link or open a .torrent. Transmission takes it on port 9091.' },
        { k: '02', title: 'Download', body: 'The file lands in Downloads/movies or Downloads/series on the phone.' },
        { k: '03', title: 'Organize', body: 'The name is read, the title and year found, and the file copied into Movies/ or TV/. Every 10 minutes, or by hand with a preview and undo.' },
        { k: '04', title: 'Watch', body: 'Jellyfin rescans on port 8096. Play it in the app, or on any screen on the same Wi-Fi.' },
      ],
      nodes: ['Magnet', 'Transmission', 'Organizer', 'Jellyfin'],
      fileIn: 'the.quiet.harbour.2023.1080p.web.mkv',
      fileOut: 'Movies/The Quiet Harbour (2023)/',
    },
    services: {
      eyebrow: 'What runs on the phone',
      title: 'Two services, one account',
      items: [
        { port: '8096', name: 'Jellyfin', body: 'Your library, playback and transcoding. Unpacked from the app on first launch.' },
        { port: '9091', name: 'Transmission', body: 'The torrent client, with its own screen in the app.' },
        { port: '7071', name: 'LAN API', body: 'Optional and off by default. Health and Transmission control for your own scripts.' },
      ],
    },
    setup: {
      eyebrow: 'First launch',
      title: 'One setup, on Wi-Fi',
      steps: [
        'Allow storage. Battery and notification access keep it running.',
        'Pick one username and password for Jellyfin and Transmission.',
        'Jellyfin installs from the app; Transmission downloads.',
        'Both start, folders are linked, and you land on your server address.',
      ],
      tip: 'Keep the phone charging while it installs.',
    },
    folders: { eyebrow: 'Where files go', title: 'Folders you can read' },
    close: {
      word: 'AUREL SERVER',
      line: 'Free and open source under GPLv3. Debug-signed beta builds for sideloading.',
      cta: 'Get the latest build',
      source: 'Source on GitHub',
    },
  },
  ar: {
    title: 'Aurel Server: خادم وسائط منزلي على هاتف أندرويد',
    description: 'يعمل Jellyfin وTransmission مباشرة على هاتف أندرويد أو جهاز TV واحد. بلا روت ولا حاويات ولا حساب سحابي.',
    nav: { download: 'تنزيل', how: 'كيف يعمل', services: 'الخدمات', lang: 'English' },
    hero: {
      eyebrow: 'خادم وسائط منزلي · أندرويد ARM64',
      h1a: 'هاتفك هو',
      h1b: '',
      serif: 'الخادم',
      sub: 'يعمل Jellyfin وTransmission مباشرة على هاتف أندرويد أو جهاز TV واحد. بلا روت ولا حاويات ولا حساب سحابي.',
      cta: 'نزّل ملف APK',
      cta2: 'شاهد كيف يعمل',
      note: 'تجريبي · نحو 150 ميغابايت، بيئة Jellyfin مضمّنة فيه',
    },
    status: {
      title: 'الخادم',
      state: 'يعمل',
      jellyfin: 'Jellyfin',
      transmission: 'Transmission',
      address: 'العنوان على هذه الشبكة',
      active: 'جاري التنزيل',
    },
    route: {
      eyebrow: 'من الرابط إلى المكتبة',
      title: 'ملف واحد، أربع محطات',
      readout: 'تم تنزيل',
      steps: [
        { k: '01', title: 'أضف', body: 'الصق رابط magnet أو افتح ملف ‎.torrent. يستلمه Transmission على المنفذ 9091.' },
        { k: '02', title: 'نزّل', body: 'يُحفظ الملف في Downloads/movies أو Downloads/series على الهاتف.' },
        { k: '03', title: 'رتّب', body: 'يُقرأ الاسم ويُعرف العنوان والسنة، ثم يُنسخ الملف إلى Movies/ أو TV/. كل 10 دقائق، أو يدويًا مع معاينة وتراجع.' },
        { k: '04', title: 'شاهد', body: 'يعيد Jellyfin الفحص على المنفذ 8096. شغّله في التطبيق أو على أي شاشة في نفس شبكة Wi-Fi.' },
      ],
      nodes: ['Magnet', 'Transmission', 'المنظّم', 'Jellyfin'],
      fileIn: 'the.quiet.harbour.2023.1080p.web.mkv',
      fileOut: 'Movies/The Quiet Harbour (2023)/',
    },
    services: {
      eyebrow: 'ما يعمل على الهاتف',
      title: 'خدمتان وحساب واحد',
      items: [
        { port: '8096', name: 'Jellyfin', body: 'مكتبتك والتشغيل وتحويل الصيغ. يُفك من التطبيق عند التشغيل الأول.' },
        { port: '9091', name: 'Transmission', body: 'برنامج التورنت، وله شاشته الخاصة في التطبيق.' },
        { port: '7071', name: 'واجهة الشبكة المحلية', body: 'اختيارية ومعطّلة افتراضيًا. حالة الخادم والتحكم في Transmission لسكربتاتك.' },
      ],
    },
    setup: {
      eyebrow: 'التشغيل الأول',
      title: 'إعداد واحد، على Wi-Fi',
      steps: [
        'اسمح بالتخزين. إذن البطارية والإشعارات يبقيه يعمل.',
        'اختر اسم مستخدم وكلمة مرور واحدة لـ Jellyfin وTransmission.',
        'يُثبَّت Jellyfin من التطبيق ويُنزَّل Transmission.',
        'تبدأ الخدمتان وتُربط المجلدات وتصل إلى عنوان خادمك.',
      ],
      tip: 'أبقِ الهاتف على الشاحن أثناء التثبيت.',
    },
    folders: { eyebrow: 'أين تذهب الملفات', title: 'مجلدات واضحة' },
    close: {
      word: 'AUREL SERVER',
      line: 'مجاني ومفتوح المصدر برخصة GPLv3. إصدارات تجريبية موقّعة للتثبيت اليدوي.',
      cta: 'احصل على أحدث إصدار',
      source: 'الشيفرة على GitHub',
    },
  },
};

window.AUREL_LINKS = {
  releases: 'https://github.com/MedRAM-RAM/Aurel-Server/releases',
  source: 'https://github.com/MedRAM-RAM/Aurel-Server',
};
