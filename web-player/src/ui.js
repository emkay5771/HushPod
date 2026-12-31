// HushPod Web Player: small helpers for drawing and moving things on the page.

import { secureUrl } from "./episodeLoader.js";
import { escapeHtml } from "./labels.js";

export const $ = (id) => document.getElementById(id);

export const ICON = {
  play: `<svg viewBox="0 0 24 24" fill="currentColor" stroke="currentColor" stroke-width="2" stroke-linejoin="round" aria-hidden="true"><path d="M8 5.5v13l10.5-6.5z"/></svg>`,
  grip: `<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" aria-hidden="true"><path d="M5 9h14M5 15h14"/></svg>`,
  close: `<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" aria-hidden="true"><path d="M7 7l10 10M17 7L7 17"/></svg>`,
  add: `<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" aria-hidden="true"><path d="M4 7h11M4 12h7M4 17h7M17 12v8M13 16h8"/></svg>`,
  added: `<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.4" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M5 12.5l4.5 4.5L19 7.5"/></svg>`,
  playNext: `<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path fill="currentColor" d="M4.5 4.5v6.4L9.6 7.7z"/><path d="M13.5 7.7H20M4 14.5h16M4 19.5h11"/></svg>`,
  queued: `<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M4 7h11M4 12h7M4 17h5M12.5 16l3 3 5-6"/></svg>`,
  // The app's round arrows, with the number of seconds inside.
  back: skipIcon("M339.5 851.5Q274 823 225.5 774.5Q177 726 148.5 660.5Q120 595 120 520Q120 503 131.5 491.5Q143 480 160 480Q177 480 188.5 491.5Q200 503 200 520Q200 637 281.5 718.5Q363 800 480 800Q597 800 678.5 718.5Q760 637 760 520Q760 403 678.5 321.5Q597 240 480 240L474 240L508 274Q520 286 519.5 302Q519 318 508 330Q496 342 479.5 342.5Q463 343 451 331L348 228Q336 216 336 200Q336 184 348 172L451 69Q463 57 479.5 57.5Q496 58 508 70Q519 82 519.5 98Q520 114 508 126L474 160L480 160Q555 160 620.5 188.5Q686 217 734.5 265.5Q783 314 811.5 379.5Q840 445 840 520Q840 595 811.5 660.5Q783 726 734.5 774.5Q686 823 620.5 851.5Q555 880 480 880Q405 880 339.5 851.5Z", 15),
  ahead: skipIcon("M339.5 851.5Q274 823 225.5 774.5Q177 726 148.5 660.5Q120 595 120 520Q120 445 148.5 379.5Q177 314 225.5 265.5Q274 217 339.5 188.5Q405 160 480 160L486 160L452 126Q440 114 440.5 98Q441 82 452 70Q464 58 480.5 57.5Q497 57 509 69L612 172Q624 184 624 200Q624 216 612 228L509 331Q497 343 480.5 342.5Q464 342 452 330Q441 318 440.5 302Q440 286 452 274L486 240L480 240Q363 240 281.5 321.5Q200 403 200 520Q200 637 281.5 718.5Q363 800 480 800Q597 800 678.5 718.5Q760 637 760 520Q760 503 771.5 491.5Q783 480 800 480Q817 480 828.5 491.5Q840 503 840 520Q840 595 811.5 660.5Q783 726 734.5 774.5Q686 823 620.5 851.5Q555 880 480 880Q405 880 339.5 851.5Z", 30),
  playPause: `<svg class="i-play" viewBox="0 0 24 24" fill="currentColor" aria-hidden="true"><path d="M8 5.2v13.6a.8.8 0 0 0 1.2.7l10.6-6.8a.8.8 0 0 0 0-1.4L9.2 4.5a.8.8 0 0 0-1.2.7z"/></svg><svg class="i-pause" viewBox="0 0 24 24" fill="currentColor" aria-hidden="true"><rect x="6.5" y="5" width="4" height="14" rx="1.2"/><rect x="13.5" y="5" width="4" height="14" rx="1.2"/></svg>`,
  station: `<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" aria-hidden="true"><circle cx="12" cy="12" r="2.2" fill="currentColor"/><path d="M8 16a5.7 5.7 0 0 1 0-8M16 8a5.7 5.7 0 0 1 0 8M5.2 18.8a9.6 9.6 0 0 1 0-13.6M18.8 5.2a9.6 9.6 0 0 1 0 13.6"/></svg>`,
};

function skipIcon(arrow, seconds) {
  return `<svg viewBox="0 0 960 960" fill="currentColor" aria-hidden="true"><path class="arrow" d="${arrow}"/><text x="480" y="622" text-anchor="middle" font-size="290" font-weight="700" letter-spacing="-8">${seconds}</text></svg>`;
}

/** The arrow goes once around, and the number stays put. */
export function spinArrow(button) {
  const arrow = button?.querySelector(".arrow");
  if (!arrow || calm()) return;
  arrow.style.transformOrigin = "480px 520px";
  const turn = button.dataset.jump > 0 ? 360 : -360;
  arrow.animate({ transform: ["rotate(0)", `rotate(${turn}deg)`] }, { duration: 420, easing: "cubic-bezier(0.22, 1, 0.36, 1)" });
}

/** The device asks for less motion. */
export const calm = () => window.matchMedia("(prefers-reduced-motion: reduce)").matches;

export function artHtml(url, name, extra = "", className = "art") {
  const src = secureUrl(url);
  const letter = escapeHtml(String(name || "").replace(/^(the|a|an)\s+/i, "").trim().charAt(0).toUpperCase());
  const img = src ? `<img src="${escapeHtml(src)}" alt="" loading="lazy" referrerpolicy="no-referrer" />` : "";
  return `<span class="${className}">${letter}${img}${extra}</span>`;
}

/** A folder: its color, with the covers of its first four shows. */
export function mosaicHtml(shows, color, className = "art") {
  const four = Array.from({ length: 4 }, (_, i) => (shows[i] ? artHtml(shows[i].imageUrl, shows[i].title) : `<span class="art"></span>`));
  return `<span class="${className} mosaic" style="--tint:${color}">${four.join("")}</span>`;
}

const WAVE_BARS = 104;

/** The bars behind the timeline. They're decoration, the same every time for an episode, and not its real loudness. */
export function waveHtml(seedText) {
  let seed = 7;
  for (const c of String(seedText)) seed = (seed * 31 + c.charCodeAt(0)) >>> 0;
  const a = 0.31 + (seed % 97) / 480;
  const b = 0.83 + (seed % 89) / 260;
  return Array.from({ length: WAVE_BARS }, (_, i) => `<i style="--h:${Math.round(16 + Math.abs(Math.sin(i * a + seed) * 42 + Math.cos(i * b) * 24))}"></i>`).join("");
}

export function setArt(el, url, name) {
  setHtml(el, artHtml(url, name).replace(/^<span class="art">|<\/span>$/g, ""));
}

/** Leaves the page alone when nothing changed, so a sync never steals the focus or restarts a picture. */
export function setHtml(el, html, { animate = false } = {}) {
  if (el._html === html) return false;
  el._html = html;
  el.innerHTML = html;
  el.classList.toggle("fresh", animate);
  if (animate) [...el.children].forEach((child, i) => child.style.setProperty("--i", i));
  return true;
}

/**
 * Changes the page while the artwork at `from` moves to its new place, `to`: an element, or a function that
 * finds it after the change. Resolves once the page has changed.
 */
export async function flyArt(from, to, change) {
  if (!document.startViewTransition || document.hidden || calm() || !from?.isConnected) return change();
  let target = null;
  from.style.viewTransitionName = "art";
  const move = document.startViewTransition(() => {
    from.style.viewTransitionName = "";
    change();
    target = typeof to === "function" ? to() : to;
    if (target) target.style.viewTransitionName = "art";
  });
  const done = () => {
    if (target) target.style.viewTransitionName = "";
  };
  move.ready.catch(() => {}); // Cut short by the next change, which is fine.
  move.finished.then(done, done);
  return move.updateCallbackDone;
}

/** Redraws a list and slides the rows that moved. Rows are matched by data-key. */
export function redrawSliding(list, redraw) {
  const before = new Map([...list.children].map((el) => [el.dataset.key, el.getBoundingClientRect().top]));
  redraw();
  if (calm()) return;
  for (const el of list.children) {
    const old = before.get(el.dataset.key);
    const dy = old === undefined ? 0 : old - el.getBoundingClientRect().top;
    if (dy) el.animate([{ transform: `translateY(${dy}px)` }, { transform: "none" }], { duration: 320, easing: "cubic-bezier(0.22, 1, 0.36, 1)" });
  }
}

/** Drag a row by its .grip, or focus the grip and use the arrow keys. Calls onMove(from, to). */
export function makeSortable(list, onMove) {
  list.addEventListener("keydown", (e) => {
    if (!e.target.closest(".grip") || (e.key !== "ArrowUp" && e.key !== "ArrowDown")) return;
    e.preventDefault();
    const row = e.target.closest("[data-key]");
    const from = [...list.children].indexOf(row);
    const to = from + (e.key === "ArrowUp" ? -1 : 1);
    if (to < 0 || to >= list.children.length) return;
    onMove(from, to);
    list.children[to]?.querySelector(".grip")?.focus();
  });
  list.addEventListener("pointerdown", (e) => {
    const grip = e.target.closest(".grip");
    if (!grip || e.button !== 0) return;
    e.preventDefault();
    const rows = [...list.children];
    const row = grip.closest("[data-key]");
    const from = rows.indexOf(row);
    const tops = rows.map((r) => r.offsetTop);
    const step = row.offsetHeight + (rows[1] ? tops[1] - tops[0] - rows[0].offsetHeight : 0);
    const startY = e.clientY;
    let to = from;
    row.classList.add("dragging");
    grip.setPointerCapture(e.pointerId);
    list.dataset.dragging = "1";
    const move = (ev) => {
      const dy = Math.max(tops[0] - tops[from], Math.min(tops[rows.length - 1] - tops[from], ev.clientY - startY));
      row.style.transform = `translateY(${dy}px)`;
      const middle = tops[from] + dy + row.offsetHeight / 2;
      to = rows.reduce((best, r, i) => (Math.abs(tops[i] + r.offsetHeight / 2 - middle) < Math.abs(tops[best] + rows[best].offsetHeight / 2 - middle) ? i : best), from);
      rows.forEach((r, i) => {
        if (r === row) return;
        r.style.transition = "transform 0.22s var(--ease)";
        r.style.transform = i > from && i <= to ? `translateY(${-step}px)` : i < from && i >= to ? `translateY(${step}px)` : "";
      });
    };
    const end = (ev) => {
      grip.removeEventListener("pointermove", move);
      grip.removeEventListener("pointerup", end);
      grip.removeEventListener("pointercancel", end);
      delete list.dataset.dragging;
      const redraw = () => {
        rows.forEach((r) => {
          r.style.transition = "";
          r.style.transform = "";
        });
        row.classList.remove("dragging");
      };
      // Draw from where the rows are now, so they settle instead of jumping back first.
      if (ev.type === "pointerup" && to !== from) onMove(from, to, redraw);
      else redraw();
    };
    grip.addEventListener("pointermove", move);
    grip.addEventListener("pointerup", end);
    grip.addEventListener("pointercancel", end);
  });
}

/** Drawn over the QR code once the browser is linked. */
export const LINKED_ICON = `<svg viewBox="0 0 80 80" role="img" aria-label="Linked"><circle cx="40" cy="40" r="36"/><path d="M25 41l11 11 20-22"/></svg>`;
