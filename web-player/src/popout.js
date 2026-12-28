// The small player that stays on top of other windows, in browsers that have one.
import { secureUrl } from "./episodeLoader.js";
import { formatTime } from "./labels.js";
import { ICON, spinArrow } from "./ui.js";

const COLORS = ["--bg", "--mid", "--high", "--border", "--fg", "--muted", "--accent", "--on-accent"];
const FONT = new URL("../fonts/google_sans_flex.woff2", import.meta.url).href;
const STYLE = `
  @font-face { font-family: "Google Sans Flex"; src: url("${FONT}") format("woff2"); font-weight: 400 700; font-display: swap; }
  * { box-sizing: border-box; margin: 0; padding: 0; }
  body { height: 100vh; display: flex; flex-direction: column; justify-content: center; gap: 10px; padding: 14px 16px; background: var(--bg); color: var(--fg); font-family: "Google Sans Flex", system-ui, sans-serif; }
  .top, .row, .buttons { display: flex; align-items: center; }
  .top { gap: 12px; }
  .art { width: 48px; height: 48px; flex-shrink: 0; display: grid; place-items: center; overflow: hidden; border-radius: 10px; background: var(--mid); color: var(--muted); font-size: 18px; font-weight: 700; }
  .art img { width: 100%; height: 100%; object-fit: cover; }
  .text { min-width: 0; }
  .title, .show { overflow: hidden; white-space: nowrap; text-overflow: ellipsis; }
  .title { font-size: 13.5px; font-weight: 700; }
  .show { margin-top: 2px; font-size: 12px; color: var(--muted); }
  .bar { height: 4px; flex-shrink: 0; overflow: hidden; border-radius: 2px; background: var(--high); }
  .bar i { display: block; width: 0; height: 100%; background: var(--accent); }
  .row { justify-content: space-between; gap: 10px; }
  .time { font-size: 11.5px; color: var(--muted); font-variant-numeric: tabular-nums; white-space: nowrap; }
  .buttons { gap: 6px; }
  button { display: grid; place-items: center; width: 40px; height: 40px; border: none; border-radius: 50%; background: none; color: var(--fg); font: inherit; white-space: nowrap; cursor: pointer; }
  button:hover:not(:disabled) { background: var(--mid); }
  button[hidden], #play.playing .i-play, #play:not(.playing) .i-pause { display: none; }
  [data-jump] svg { width: 30px; height: 30px; }
  button:disabled { opacity: 0.5; cursor: default; }
  button:focus-visible { outline: 2px solid var(--accent); outline-offset: 2px; }
  #play, #play:hover:not(:disabled) { background: var(--accent); color: var(--on-accent); }
  #play:hover:not(:disabled) { filter: brightness(1.08); }
  #play svg { width: 22px; height: 22px; }
  #play.words { width: auto; padding: 0 16px; border-radius: 999px; font-size: 12.5px; font-weight: 700; }
`;
const BODY = `
  <div class="top"><div class="art" id="art"></div><div class="text"><div class="title" id="title"></div><div class="show" id="show"></div></div></div>
  <div class="bar"><i id="fill"></i></div>
  <div class="row"><div class="time" id="time"></div><div class="buttons">
    <button id="back" data-jump="-15" title="Back 15 seconds" aria-label="Back 15 seconds">${ICON.back}</button><button id="play"></button><button id="ahead" data-jump="30" title="Forward 30 seconds" aria-label="Forward 30 seconds">${ICON.ahead}</button>
  </div></div>
`;

/** What the small player shows for an episode in this state. */
export function popoutView({ episode, state, hasAudio, paused }) {
  const show = episode?.showTitle || "";
  const withShow = (text) => [show, text].filter(Boolean).join(" · ");
  if (!episode) return { title: "HushPod", show: "Nothing playing", play: "Play", action: null, canJump: false };
  const view = { title: episode.title || "", show, play: paused ? "Play" : "Pause", action: "toggle", canJump: hasAudio };
  if (state === "preparing") return { ...view, show: withShow("Getting ready"), action: null };
  if (state === "error") return { ...view, show: withShow("Couldn't load"), action: null };
  if (state === "unscanned") {
    // The jump buttons make room: there's nothing to jump in until it plays.
    return { ...view, show: withShow("Not filtered yet"), play: hasAudio ? "Play without filtering" : "Play", action: hasAudio ? "unfiltered" : null, canJump: false };
  }
  if (state === "unfiltered") return { ...view, show: withShow("Not filtered") };
  return view;
}

export class Popout {
  /** `read` returns what `popoutView` needs. `actions` has toggle, unfiltered and jump. */
  constructor(audioEl, { read, actions }) {
    this.audio = audioEl;
    this.read = read;
    this.actions = actions;
    this.win = null;
    for (const event of ["play", "pause", "timeupdate", "durationchange", "emptied"]) audioEl.addEventListener(event, () => this.render());
    new MutationObserver(() => this.paint()).observe(document.documentElement, { attributes: true, attributeFilter: ["data-theme"] });
  }

  static get supported() {
    return "documentPictureInPicture" in window;
  }

  async open() {
    const win = await window.documentPictureInPicture.requestWindow({ width: 360, height: 156 });
    const doc = win.document;
    doc.title = "HushPod";
    doc.documentElement.lang = "en";
    const style = doc.createElement("style");
    style.textContent = STYLE;
    doc.head.append(style);
    doc.body.innerHTML = BODY;
    const on = (id, handler) => doc.getElementById(id).addEventListener("click", handler);
    on("back", () => this.actions.jump(-15));
    on("ahead", () => this.actions.jump(30));
    on("play", () => this.actions[popoutView(this.read()).action]?.());
    win.addEventListener("pagehide", () => {
      if (this.win === win) this.win = null;
    });
    this.win = win;
    this.artUrl = null;
    this.paint();
    this.render();
  }

  close() {
    this.win?.close();
    this.win = null;
  }

  /** Copies the page's colors, which change with the theme. */
  paint() {
    if (!this.win) return;
    const page = getComputedStyle(document.documentElement);
    const root = this.win.document.documentElement;
    for (const name of COLORS) root.style.setProperty(name, page.getPropertyValue(name));
  }

  render() {
    if (!this.win) return;
    const doc = this.win.document;
    const el = (id) => doc.getElementById(id);
    const now = this.read();
    const view = popoutView(now);
    el("title").textContent = view.title;
    el("show").textContent = view.show;
    this.renderPlay(el("play"), view, now.paused);
    el("back").hidden = el("ahead").hidden = view.action === "unfiltered";
    el("back").disabled = el("ahead").disabled = !view.canJump;
    const { currentTime, duration } = this.audio;
    const known = Number.isFinite(duration) && duration > 0;
    el("fill").style.width = known ? `${Math.min(100, (currentTime / duration) * 100)}%` : "0";
    el("time").textContent = known ? `${formatTime(currentTime)} / ${formatTime(duration)}` : "";
    this.renderArt(el("art"), now.episode);
  }

  /** A round button, except when playing means giving up the filtering. That needs saying in words. */
  renderPlay(button, view, paused) {
    const words = view.action === "unfiltered";
    if (button.classList.contains("words") !== words || !button.firstChild) {
      button.classList.toggle("words", words);
      if (words) button.textContent = view.play;
      else button.innerHTML = ICON.playPause;
    }
    button.classList.toggle("playing", !paused);
    button.title = words ? "" : view.play;
    button.setAttribute("aria-label", view.play);
    button.disabled = !view.action;
  }

  spin(seconds) {
    spinArrow(this.win?.document.querySelector(`[data-jump="${seconds}"]`));
  }

  renderArt(box, episode) {
    const url = secureUrl(episode?.imageUrl) || "";
    const letter = (episode?.showTitle || "H").slice(0, 1).toUpperCase();
    if (this.artUrl === url + letter) return;
    this.artUrl = url + letter;
    box.textContent = letter;
    if (!url) return;
    const img = box.ownerDocument.createElement("img");
    img.alt = "";
    img.onload = () => {
      if (this.artUrl === url + letter) box.replaceChildren(img);
    };
    img.src = url;
  }
}
