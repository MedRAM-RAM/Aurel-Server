# Aurel Server project page

A one-page site for Aurel Server, built with the `scrolltide-ai-studio` skill (`.claude/skills/scrolltide-ai-studio`) in
single-file mode: plain HTML, CSS and JS, no build step, no library build.

- **Scroll moment:** scrolling carries one download along a line from a magnet link through Transmission and the
  organizer into the Jellyfin library (a pinned 380svh stage, `patterns/drawn.md`). The download counter belongs to the
  Download leg; the file name turns into its library folder on the Organize leg.
- **Look:** Scrolltide house style inside the app's own brand (`DESIGN.md`): tinted paper ground, one violet accent
  (`#6D28D9`, the app's default Violet), pill actions, 28px cards, Inter + one Instrument Serif word + JetBrains Mono.
- **Words:** every string, English and Arabic, is in `content.js`. `?lang=ar` or the nav toggle switches to Arabic RTL.
  The file name in the route is an example, not a real download.
- **Motion:** one rAF loop with Lenis (pinned CDN build, smoothing off under reduced motion); reveals are visible without JS.

## Check it

```bash
node .claude/skills/scrolltide-ai-studio/scripts/scrollshot.mjs site/index.html shots \
  --stops 0,10,20,30,40,50,60,70,80,90,100 --reduced
```

Last check: nothing blocking (no errors, failed requests, broken images or sideways scroll) on desktop 1440x900 and
phone 390x844, English and Arabic, with and without reduced motion.

## Publish

Live at https://aurel.medram.win, served by GitHub Pages from `MedRAM-RAM/aurel.github.io` (branch `main`, workflow
`pages.yml`, `CNAME` aurel.medram.win). DNS (Cloudflare, zone medram.win): `aurel` CNAME `medram-ram.github.io`, DNS only.

That repository holds a copy of this folder's `index.html`, `styles.css`, `main.js`, `content.js` and `favicon.svg`. To
publish a change, edit it here, copy those files over, and push to `main` there; the deploy takes about a minute.
