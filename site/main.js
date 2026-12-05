(() => {
  const clamp = (v, min = 0, max = 1) => Math.min(max, Math.max(min, v));
  const range = (v, a, b) => clamp((v - a) / (b - a));
  const easeOutCubic = (t) => 1 - (1 - t) ** 3;
  const reduced = matchMedia('(prefers-reduced-motion: reduce)').matches;

  // Language: English by default, Arabic from ?lang=ar, the saved choice, or the toggle.
  const CONTENT = window.AUREL_CONTENT;
  const LINKS = window.AUREL_LINKS;
  const pick = (obj, path) => path.split('.').reduce((o, k) => (o == null ? o : o[k]), obj);
  let lang = new URLSearchParams(location.search).get('lang') || safeGet('aurel-lang') || 'en';
  if (!CONTENT || !CONTENT[lang]) lang = 'en';

  function safeGet(k) { try { return localStorage.getItem(k); } catch { return null; } }
  function safeSet(k, v) { try { localStorage.setItem(k, v); } catch { /* private mode */ } }

  function applyLang(next) {
    if (!CONTENT) return;
    lang = next;
    const c = CONTENT[lang];
    const root = document.documentElement;
    root.lang = lang;
    root.dir = lang === 'ar' ? 'rtl' : 'ltr';
    document.title = c.title;
    document.querySelector('meta[name="description"]').setAttribute('content', c.description);
    document.querySelectorAll('[data-k]').forEach((el) => {
      const v = pick(c, el.dataset.k);
      if (typeof v !== 'string') return;
      el.textContent = v;
      el.hidden = v === '';
    });
    const toggle = document.querySelector('.nav__lang');
    toggle.lang = lang === 'ar' ? 'en' : 'ar';
    document.querySelectorAll('[data-link]').forEach((a) => { a.href = LINKS[a.dataset.link]; });
    stepIndex = -1;
    fileDone = null;
    lastRoute = -1;
    fits.forEach((fit) => fit());
  }

  document.querySelector('.nav__lang').addEventListener('click', () => {
    const next = lang === 'ar' ? 'en' : 'ar';
    safeSet('aurel-lang', next);
    applyLang(next);
  });

  // One loop runs the page: Lenis first, then every scroll-driven part reads its own progress.
  let lenis = null;
  if (!reduced && window.Lenis) lenis = new window.Lenis({ lerp: 0.09, smoothWheel: true, wheelMultiplier: 0.9 });
  const subscribers = new Set();
  const loop = (t) => {
    lenis?.raf(t);
    subscribers.forEach((fn) => fn(t));
    requestAnimationFrame(loop);
  };
  requestAnimationFrame(loop);

  document.querySelectorAll('a[href^="#"]').forEach((a) => {
    a.addEventListener('click', (e) => {
      const target = document.querySelector(a.getAttribute('href'));
      if (!target) return;
      e.preventDefault();
      if (lenis) lenis.scrollTo(target, { duration: 1.4 });
      else target.scrollIntoView();
    });
  });

  // The route: four legs, a rider on the active one, a download counter that belongs to leg 2.
  // 0.06–0.92  the four legs draw one after another; the rest is arrival and departure.
  const WINDOW = [0.06, 0.92];
  const SIZE_GB = 4.2;
  const stage = document.querySelector('#route');
  const gb = stage.querySelector('.gb');
  const bars = [...stage.querySelectorAll('.steps li')];
  const stepK = stage.querySelector('.step__k');
  const stepTitle = stage.querySelector('.step__title');
  const stepBody = stage.querySelector('.step__body');
  const file = stage.querySelector('.file');
  const fileName = stage.querySelector('.file__name');
  const svgs = [...stage.querySelectorAll('svg.route')].map((svg) => ({
    svg,
    legs: [...svg.querySelectorAll('.legs path')],
    nodes: [...svg.querySelectorAll('.nodes > g')],
    rider: svg.querySelector('.rider'),
  }));
  let stepIndex = -1;
  let fileDone = null;
  let lastRoute = -1;

  subscribers.add(() => {
    const rect = stage.getBoundingClientRect();
    const vh = window.innerHeight;
    if (rect.bottom < 0 || rect.top > vh) return;
    const p = clamp(-rect.top / Math.max(1, rect.height - vh));
    if (Math.abs(p - lastRoute) < 0.00005) return;
    lastRoute = p;

    const view = svgs.find((v) => v.svg.getBoundingClientRect().width > 0);
    if (!view) return;
    const u = range(p, ...WINDOW) * view.legs.length;
    const active = clamp(Math.floor(u), 0, view.legs.length - 1);

    view.legs.forEach((path, i) => {
      const k = easeOutCubic(clamp(u - i));
      path.style.strokeDashoffset = String(1 - k);
      if (i === active) {
        const pt = path.getPointAtLength(path.getTotalLength() * k);
        view.rider.setAttribute('transform', `translate(${pt.x} ${pt.y})`);
      }
      view.nodes[i].classList.toggle('is-on', u >= i + 1 || (i === 0 && u >= 0.98));
    });

    gb.textContent = (easeOutCubic(clamp(u - 1)) * SIZE_GB).toFixed(1);

    const done = u >= 2.6;
    if (done !== fileDone) {
      fileDone = done;
      const r = CONTENT ? CONTENT[lang].route : null;
      if (r) fileName.textContent = done ? r.fileOut : r.fileIn;
      file.classList.toggle('is-done', done);
    }

    if (active !== stepIndex) {
      stepIndex = active;
      const s = CONTENT ? CONTENT[lang].route.steps[active] : null;
      if (s) {
        stepK.textContent = s.k;
        stepTitle.textContent = s.title;
        stepBody.textContent = s.body;
      }
      bars.forEach((b, i) => b.classList.toggle('is-on', i <= active));
    }
  });

  // Closing wordmark: measured to the container's width, not guessed in vw.
  const fits = [];
  document.querySelectorAll('.wordmark').forEach((el) => {
    const parent = el.parentElement;
    const fit = () => {
      el.style.fontSize = '100px';
      const natural = el.offsetWidth;
      if (natural > 0) el.style.fontSize = `${(100 * parent.clientWidth) / natural}px`;
    };
    fits.push(fit);
    document.fonts?.ready.then(fit);
    new ResizeObserver(fit).observe(parent);
  });

  // Reveals, once each, never replayed on the way back up.
  const targets = document.querySelectorAll('[data-reveal]');
  if ('IntersectionObserver' in window && !reduced) {
    const io = new IntersectionObserver((entries) => {
      for (const e of entries) {
        if (!e.isIntersecting) continue;
        e.target.classList.add('is-in');
        io.unobserve(e.target);
      }
    }, { rootMargin: '0px 0px -10% 0px' });
    targets.forEach((el) => io.observe(el));
  } else {
    targets.forEach((el) => el.classList.add('is-in'));
  }

  applyLang(lang);
})();
