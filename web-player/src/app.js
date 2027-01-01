// HushPod Web Player: the page.
import { HushPodApi, detectBrowserName, resolveApiBase } from "./api.js";
import { phoneToBrowserMs } from "./alignment.js";
import { HushAudioEngine } from "./audioEngine.js";
import {
  deriveHmacKey,
  generateClaimSecret,
  generatePairingKeypair,
  importSyncAesKey,
  sha256Hex,
  unwrapSyncKeyFromPhone,
} from "./crypto.js";
import { appFor, detectPhone } from "./device.js";
import { loadEpisode, secureUrl } from "./episodeLoader.js";
import { parseFeed } from "./feed.js";
import { clearSyncKeys, loadSyncKeys, saveSyncKeys } from "./keyStore.js";
import { escapeHtml, filterBadge, filterOffer, formatDay, formatLength, formatTime, linkProblem, hoursLeft, planInfo, segmentKind, segmentLine, segmentName, skippedLine, skippedText, wordActionName } from "./labels.js";
import { FOLDER_COLORS, comingUp, findEpisodes, folderColor, folderOf, inProgress, libraryCards, moveShow, newFolder, nextInQueue, nextInStation, playedElsewhere, safeColor, showsIn, sortedShows, stationEpisodes, withNext } from "./library.js";
import { PlayerController } from "./playerController.js";
import { Popout } from "./popout.js";
import { renderQrSvg } from "./qr.js";
import { chaptersIn, readChapters, renderNotes } from "./showNotes.js";
import { pairingLink } from "./pairingLink.js";
import { SyncLoop } from "./syncLoop.js";
import { CloudScans, filtersFor, scanProblem, unusableWords, withCurrentFilters } from "./webScan.js";
import { soundName } from "./muteSounds.js";
import { formatCueText, HIDDEN_WORD, loadTranscript, speakerName, transcriptLines } from "./transcript.js";
import { $, ICON, artHtml, calm, flyArt, LINKED_ICON, makeSortable, mosaicHtml, redrawSliding, setArt, setHtml, spinArrow, waveHtml } from "./ui.js";

const EPISODES_AT_ONCE = 100;
const FEED_KEPT_MS = 15 * 60 * 1000;
const EMPTY = { subscriptions: [], queue: [], currentEpisode: null, currentAt: 0, playback: [], folders: [], stations: [], filterProfile: null };
/** The same names the phone uses. It can also cut a word out, which this page has no button for. */
const MODE_NAMES = { bleep: "Bleep", mute: "Mute", volume_duck: "Lower volume", micro_skip: "Cut" };
const FILTERS_READY = "The filters for this episode are ready.";
const PLAY_RIGHT_AWAY_KEY = "hp_play_right_away";
const FILTER_PREFS_KEY = "hp_filter_prefs";

function loadFilterPrefs() {
  try {
    const raw = JSON.parse(localStorage.getItem(FILTER_PREFS_KEY) || "{}");
    return {
      skipAds: raw.skipAds !== false,
      filterWords: raw.filterWords !== false,
      wordMode: ["match", "bleep", "mute", "volume_duck"].includes(raw.wordMode) ? raw.wordMode : "match",
    };
  } catch {
    return { skipAds: true, filterWords: true, wordMode: "match" };
  }
}

let filterPrefs = loadFilterPrefs();
let transcriptCues = [];
let transcriptFollow = true;
let activeCueIndex = -1;
let transcriptReqId = 0;
let panelWanted = null; // The panel picked under the player, kept from one episode to the next.
let controlsAway = false; // Scrolled out of sight on Now Playing, so the small bar takes over.
const narrow = window.matchMedia("(max-width: 780px)");

let pairState = null; // { sessionId, claimSecret, privateKey, publicKeyBase64 }
let pairTimer = null;
let linking = false;
let session = null; // { token, userId, deviceId, deviceName }
let syncLoop = null;
let snapshot = EMPTY;
let hasSynced = false;
let lastSyncedAt = 0;
let syncText = "Connecting…";
let queueWork = Promise.resolve();
let queueChanges = 0;
let tab = "queue";
let openShow = null; // The show whose episodes are on screen.
let openEpisodes = [];
let listedEpisodes = []; // The ones on screen: found by the search, in the chosen order.
let episodesShown = EPISODES_AT_ONCE;
const oldestFirst = new Set(); // Shows whose episodes were put in that order.
let openFolderId = null;
let openStationId = null;
let usedAt = 0; // When the open episode was chosen, played or paused here.
let playingStationId = null; // The station the open episode was started from, or null for anything else.
let cards = { folders: [], shows: [] }; // What the library has on screen.
let started = []; // In Progress, as on screen.
let sideItems = []; // The column on the right, as on screen.
let editedFolder = null;
let folderForShow = null; // A new folder being made for this show.
let movedShow = null;
let chapters = [];
let statusText = "";
let entitlement = null; // The plan and its hours, as last read.
let planRead = Promise.resolve();
let dragging = false;
let toastTimer = null;
let toastAction = null;
const feeds = new Map();
const phone = detectPhone();

const api = new HushPodApi(resolveApiBase());
api.onTokenRefreshed = (data) => {
  if (session) saveSession({ ...session, token: data.accessToken });
};
api.onAuthExpired = () => {
  if (!session) return; // Several requests can fail at once; only the first one matters.
  leavePlayer();
  startPairing("This browser isn't linked any more. Scan the code to link it again.");
};

const audioEl = $("audioEl");
const engine = new HushAudioEngine(audioEl, {
  onSkip: showSkip,
  onStateChange: renderFilterState,
  onError: async (message) => {
    if (!(await player.handleAudioError())) setMessage(player.loaded?.failMessage ?? message);
  },
});
const scans = new CloudScans({ api, getSync: () => syncLoop, onChange: onScanChange, onDone: onScanDone });
const player = new PlayerController({
  engine,
  api,
  load: async (episode, record, options) => {
    await planRead;
    const current = record && syncLoop ? await withCurrentFilters(record, syncLoop, api) : record;
    return loadEpisode(episode, current, { ...options, canFilterHere: canFilterHere(episode) });
  },
  onStatus: setMessage,
  onEpisode: renderEpisode,
  onFinished: playNext,
  onFilters: () => {
    switchToNewFilters();
    sayFiltersReady();
  },
});
const popout = new Popout(audioEl, {
  read: () => ({ episode: player.episode, state: player.playsUnfiltered ? "unfiltered" : engine.filterState, hasAudio: engine.hasAudio, paused: audioEl.paused }),
  actions: { toggle: () => togglePlay(), unfiltered: () => player.play({ userChoseUnfiltered: true }), jump: (seconds) => jump(seconds) },
});

const sameEpisode = (a, b) => Boolean(a && b) && a.guid === b.guid && a.feedUrl === b.feedUrl;
const inQueue = (episode) => snapshot.queue.some((item) => sameEpisode(item, episode));
const subscriptionTo = (feedUrl) => snapshot.subscriptions.find((s) => s.feedUrl === feedUrl);
const isCurrent = (episode) => sameEpisode(player.episode, episode);
const isPlayed = (episode) => Boolean(syncLoop?.findPlayback(episode)?.played);
const stationById = (id) => snapshot.stations.find((s) => s.id === id) ?? null;
/** Stations with filters of their own play an episode differently from everywhere else. */
const filtersOf = (episode) => (stationById(episode?.stationId)?.ownFilters ? episode.stationId : null);

// ---- Session ----

function loadSavedSession() {
  try {
    const saved = JSON.parse(localStorage.getItem("hp_session"));
    if (saved?.token && saved?.deviceId) return saved;
  } catch {}
  return null;
}

function saveSession(next) {
  session = next;
  if (next) localStorage.setItem("hp_session", JSON.stringify(next));
  else localStorage.removeItem("hp_session");
  api.setToken(next?.token ?? null);
}

function showView(name) {
  document.querySelectorAll(".view").forEach((view) => view.classList.toggle("active", view.id === `view-${name}`));
}

/** Another account may use this browser next, so nothing of this one stays playing or on screen. */
function leavePlayer() {
  engine.pause();
  engine.setEpisode({ src: "", state: "unscanned" });
  player.sync = null;
  player.episode = null;
  scans.stop();
  entitlement = null;
  syncLoop?.resetState();
  syncLoop = null;
  clearSyncKeys();
  saveSession(null);
  hasSynced = false;
  feeds.clear();
  hideToast();
  document.querySelectorAll("dialog[open]").forEach((d) => d.close());
  popout.close();
  $("mini").hidden = true;
  $("currentPlayingBox").hidden = true;
  $("plusMark").hidden = true;
  transcriptCues = [];
  activeCueIndex = -1;
  $("mood").replaceChildren();
  $("nowPlaying").hidden = true;
  $("nothingPlaying").hidden = false;
  document.title = "HushPod Web";
  playingStationId = null;
  openStationId = null;
  $("librarySearch").value = "";
  openLibrary();
  renderSnapshot(EMPTY);
  goTo("queue");
}

// ---- Linking ----

/** On a phone we have an app for, suggest it once before linking. */
function offerApp(app) {
  $("getAppBtn").textContent = `Get it on ${app.store}`;
  $("getAppBtn").href = app.url;
  $("appNeeds").textContent = `Needs ${app.needs}.`;
  showView("app");
}

async function startPairing(message = "") {
  showView("pair");
  clearInterval(pairTimer);
  pairState = null;
  $("codeTime").textContent = "";
  $("pairCodeInput").value = "";
  drawCode();
  $("pairStatus").textContent = message;
  $("copyCodeBtn").disabled = true;
  $("qrOver").hidden = true;
  $("linked").hidden = true;
  $("qrPayload").innerHTML = `<div class="spinner" role="status" aria-label="Getting a QR code"></div>`;
  try {
    const claimSecret = generateClaimSecret();
    const keypair = await generatePairingKeypair();
    const { data } = await api.pairStart(keypair.publicKeyBase64, await sha256Hex(claimSecret), detectBrowserName());
    pairState = { sessionId: data.sessionId, claimSecret, privateKey: keypair.privateKey, publicKeyBase64: keypair.publicKeyBase64 };
    const code = pairingLink(data.sessionId, keypair.publicKeyBase64);
    $("qrPayload").innerHTML = renderQrSvg(code, { sizePx: 216 });
    $("qrPayload").dataset.payload = code;
    $("copyCodeBtn").disabled = false;
    const countDown = () => {
      const left = data.expiresAtEpochSec - Date.now() / 1000;
      if (left <= 0) coverQr("This code has expired.");
      else $("codeTime").textContent = `Expires in ${formatTime(left)}`;
    };
    clearInterval(pairTimer);
    pairTimer = setInterval(countDown, 1000);
    countDown();
  } catch (err) {
    coverQr(err?.code === "RATE_LIMITED" ? "Too many tries. Wait a while, then try again." : "Couldn't connect to HushPod.");
  }
}

function coverQr(text) {
  clearInterval(pairTimer);
  $("codeTime").textContent = "";
  $("qrOverText").textContent = text;
  $("newCodeBtn").textContent = pairState ? "Get a new code" : "Try again";
  $("qrOver").hidden = false;
  $("copyCodeBtn").disabled = true;
  pairState = null;
}

/** Shows what's typed in the six boxes. */
function drawCode() {
  const typed = $("pairCodeInput").value;
  document.querySelectorAll("#codeBoxes span").forEach((box, i) => {
    box.textContent = typed[i] ?? "";
    box.classList.toggle("next", i === Math.min(typed.length, 5));
  });
}

/** For phones that can't scan. The link alone links nothing: the phone still has to approve it. */
async function copyPairingCode() {
  const code = $("qrPayload").dataset.payload;
  const note = $("pairStatus");
  if (!code) return;
  try {
    await navigator.clipboard.writeText(code);
    note.style.overflowWrap = "";
    note.textContent = phone
      ? "Copied. Now open HushPod and paste it under Settings, Link another device."
      : "Copied. Send it to your phone and open it there.";
  } catch {
    // Some browsers refuse the clipboard, so show the text to copy by hand.
    note.textContent = code;
    note.style.userSelect = "all";
    note.style.overflowWrap = "anywhere";
  }
}

async function submitPairingCode() {
  const code = $("pairCodeInput").value.replace(/\D/g, "");
  const note = $("pairStatus");
  if (linking) return;
  if (!pairState) {
    note.textContent = "Get a new QR code first, then scan it.";
    return;
  }
  if (code.length !== 6) {
    note.textContent = "Type all 6 digits.";
    return;
  }
  linking = true;
  $("codeBoxes").classList.remove("wrong");
  $("pairSubmitBtn").disabled = true;
  note.textContent = "Linking…";
  try {
    const pair = pairState;
    const { status, data } = await api.pairClaim(pair.sessionId, pair.claimSecret, code);
    if (status === 202 || data.status === "pending") {
      note.textContent = "Your phone hasn't approved this yet. Scan the QR code and say yes on your phone.";
      return;
    }
    // Keep the key before telling the server it arrived. The browser can use it but never read it back.
    const syncKey = await unwrapSyncKeyFromPhone(pair.privateKey, pair.publicKeyBase64, pair.sessionId, data.encryptedSyncKey);
    const keys = { aesKey: await importSyncAesKey(syncKey), hmacKey: await deriveHmacKey(syncKey) };
    syncKey.fill(0);
    await saveSyncKeys(keys.aesKey, keys.hmacKey);
    await api.pairAck(pair.sessionId, pair.claimSecret);
    clearInterval(pairTimer);
    $("codeTime").textContent = "";
    pairState = null;
    saveSession({ token: data.accessToken, userId: data.userId, deviceId: data.deviceId, deviceName: data.deviceName });
    note.textContent = "Linked. Getting your shows…";
    $("linked").innerHTML = LINKED_ICON;
    $("linked").hidden = false;
    prepareSync(keys);
    await new Promise((resolve) => setTimeout(resolve, 1000));
    if (session) {
      showView("player");
      rememberPlace();
    }
  } catch (err) {
    const problem = linkProblem(err);
    note.textContent = problem.text;
    if (problem.needsNewCode) coverQr(err.code === "EXPIRED" ? "This code has expired." : "This code no longer works.");
    else {
      $("codeBoxes").classList.remove("wrong");
      void $("codeBoxes").offsetWidth; // Lets the shake play again.
      $("codeBoxes").classList.add("wrong");
      $("pairCodeInput").select();
    }
  } finally {
    linking = false;
    $("pairSubmitBtn").disabled = false;
  }
}

/** Starts syncing. The page behind the linking screen fills in meanwhile. */
function prepareSync(keys) {
  setSyncText("Connecting…");
  setHtml($("queueList"), `<div class="skeleton"></div>`.repeat(5));
  setHtml($("sideList"), `<div class="skeleton"></div>`.repeat(4));
  setHtml($("libraryList"), `<div class="skeleton"></div>`.repeat(8));
  syncLoop?.stop();
  syncLoop = new SyncLoop(api, keys, { onStateChange: renderSnapshot, onSyncResult: renderSyncResult });
  player.sync = syncLoop;
  syncLoop.start();
  planRead = loadPlan();
}

/** The plus beside the name, and the membership in Settings. */
async function loadPlan() {
  const { data } = await api.getEntitlement().catch(() => ({}));
  if (!data || !session) return;
  entitlement = data;
  const plan = planInfo(data);
  $("plusMark").hidden = $("planMark").hidden = !plan.active;
  $("plan").hidden = false;
  $("planName").textContent = plan.name;
  $("planDetails").textContent = plan.details.join(" · ");
  if (player.episode) renderFilterState(engine.filterState);
}

function setSyncText(text) {
  syncText = text;
  $("syncSub").textContent = text;
  $("deviceSync").textContent = text;
}

function renderSyncResult({ ok, error }) {
  $("syncDot").classList.toggle("ok", ok);
  if (ok) {
    lastSyncedAt = Date.now();
    setSyncText("Up to date");
    return;
  }
  if (error?.code === "FEATURE_DISABLED") setSyncText("Needs HushPod Plus");
  else {
    const minutes = Math.round((Date.now() - lastSyncedAt) / 60000);
    setSyncText(!lastSyncedAt ? "Can't sync right now" : minutes < 1 ? "Can't sync right now" : `Last synced ${minutes} min ago`);
  }
  if (!hasSynced) {
    const text = error?.code === "FEATURE_DISABLED" ? "Listening in a browser needs HushPod Plus. You can get it in the app on your phone." : "Can't reach HushPod right now. Your shows will appear when it's back.";
    for (const id of ["queueList", "progressList", "stationList", "libraryList"]) setHtml($(id), `<p class="empty">${text}</p>`);
    setHtml($("sideList"), "");
  }
}

// ---- Moving around ----

/** Makes the browser's Back button and Reload work. Addresses stay out of the URL: private feeds have secret ones. */
function rememberPlace() {
  if (!session) return history.replaceState(null, "");
  const show = openShow && { feedUrl: openShow.feedUrl, title: openShow.title, author: openShow.author, imageUrl: openShow.imageUrl };
  const inLibrary = tab === "library";
  const place = {
    device: session.deviceId,
    tab,
    show: inLibrary ? show : null,
    folder: inLibrary ? openFolderId : null,
    adding: inLibrary && !$("searchPage").hidden,
    station: tab === "stations" ? openStationId : null,
  };
  const now = history.state;
  const key = (p) => JSON.stringify([p?.tab, p?.show?.feedUrl ?? null, p?.folder ?? null, Boolean(p?.adding), p?.station ?? null]);
  if (now?.device === place.device && key(now) === key(place)) return;
  if (now?.device === place.device) history.pushState(place, "");
  else history.replaceState(place, "");
}

function returnTo(place) {
  if (!session || place?.device !== session.deviceId) return;
  if (place.show) {
    openFolderId = place.folder ?? null;
    return openShowPage(place.show, null, { remember: false });
  }
  if (place.tab === "library") openLibrary({ folder: place.folder, adding: place.adding });
  if (place.tab === "stations") openStation(place.station ?? null);
  // After a reload nothing is open yet, so Now Playing would be empty.
  goTo(place.tab === "player" && !player.episode ? "queue" : place.tab, { remember: false });
}

function goTo(next, { remember = true } = {}) {
  tab = next;
  if (remember) rememberPlace();
  document.querySelectorAll(".nav-item[data-tab]").forEach((btn) => {
    btn.classList.toggle("active", btn.dataset.tab === next);
    if (btn.dataset.tab === next) btn.setAttribute("aria-current", "page");
    else btn.removeAttribute("aria-current");
  });
  document.querySelectorAll(".tab-panel").forEach((panel) => panel.classList.toggle("active", panel.id === `tab-${next}`));
  $("stage").scrollTop = 0;
  controlsAway = false;
  renderMini();
  renderQueue(); // The time left has moved on since it was last on screen.
  if (next === "progress") renderProgress();
  if (next === "stations") renderStations();
  renderRail();
}

/** The bar at the bottom, whenever the player's own controls aren't on screen. */
function renderMini() {
  const show = Boolean(player.episode) && (tab !== "player" || controlsAway);
  $("mini").hidden = !show;
  $("miniPlayerBtn").hidden = tab === "player";
  document.body.classList.toggle("has-mini", show);
}

function openPlayer() {
  if (tab === "player") $("stage").scrollTo({ top: 0, behavior: calm() ? "auto" : "smooth" });
  else flyArt($("miniArt"), $("epArt"), () => goTo("player"));
}

// ---- Lists ----

function progressOf(episode) {
  const saved = syncLoop?.findPlayback(episode);
  const live = isCurrent(episode) && engine.hasStarted && Number.isFinite(audioEl.duration);
  const durationMs = live ? audioEl.duration * 1000 : saved?.durationMs || episode.durationMs || 0;
  const positionMs = live ? audioEl.currentTime * 1000 : saved?.positionMs || 0;
  const played = Boolean(saved?.played) && !live;
  return { played, positionMs, durationMs, percent: played ? 100 : durationMs ? Math.min(100, Math.round((positionMs / durationMs) * 100)) : 0 };
}

function timeLeft(episode) {
  const { played, positionMs, durationMs } = progressOf(episode);
  return played ? 0 : Math.max(0, durationMs - positionMs);
}

function lengthText(episode) {
  const { played, positionMs, durationMs } = progressOf(episode);
  if (played) return "Played";
  if (positionMs > 30_000 && durationMs > positionMs) return `${formatLength(durationMs - positionMs)} left`;
  return formatLength(durationMs);
}

function filterText(episode, { always }) {
  if (scans.find(episode)) return "Filtering…";
  if (syncLoop?.findSegments(episode)) return "Filtered";
  if (episode.scanned) return "Almost ready";
  return always ? "Not filtered yet" : "";
}

const coverHtml = (episode) => (isCurrent(episode) ? `<span class="bars" aria-hidden="true"><i></i><i></i><i></i></span>` : `<span class="cover">${ICON.play}</span>`);

function episodeRow(episode, { attribute, index, details, art = false, always = false, after = "" }) {
  const { percent, played } = progressOf(episode);
  const filter = filterText(episode, { always });
  const cover = coverHtml(episode);
  // On narrow screens the filter state moves from its own label into the line under the title.
  return `<div class="list-row${isCurrent(episode) ? " current" : ""}" data-key="${escapeHtml(`${episode.feedUrl} ${episode.guid}`)}">
    <button class="row-btn" ${attribute}="${index}">
      ${art ? artHtml(episode.imageUrl, episode.showTitle, cover) : `<span class="row-play">${isCurrent(episode) ? cover : ICON.play}</span>`}
      <span class="row-text"><strong>${escapeHtml(episode.title || "Episode")}</strong><span class="sub">${escapeHtml(details.filter(Boolean).join(" · "))}${filter ? `<span class="state">${filter}</span>` : ""}</span>
      ${percent > 0 && !played ? `<span class="row-bar"><i style="width:${percent}%"></i></span>` : ""}</span>
      ${filter ? `<span class="chip${filter === "Filtered" ? " ok" : ""}">${filter}</span>` : ""}
    </button>${after}</div>`;
}

function renderSnapshot(next) {
  const first = !hasSynced && next !== EMPTY;
  hasSynced = next !== EMPTY;
  if (first) scans.resume(); // It needs the filters that have just arrived.
  // A change made here a moment ago may not have been saved yet, so don't show the old order meanwhile.
  snapshot = queueChanges ? { ...next, queue: snapshot.queue } : next;
  renderQueue({ animate: first });
  renderProgress({ animate: first });
  renderStations({ animate: first });
  renderLibrary({ animate: first });
  renderRail();
  syncFilterControls();
  if (openShow) {
    renderShowHead();
    renderEpisodes();
  }
  if (player.episode) {
    renderStationChip();
    if (canFollow() && playedElsewhere(player.episode, usedAt, next)) {
      openEpisode(next.currentEpisode, { autoplay: false, stay: true, followed: true });
    }
    // If paused on an episode and another device moved ahead, follow it live.
    else if (audioEl.paused && engine.filterState !== "preparing") {
      const moved = player.syncRemotePosition(syncLoop?.findPlayback(player.episode));
      if (moved) {
        renderTime();
        showToast(`Updated from your phone · ${formatTime(moved.seconds)}`);
      }
    }
  } else if (next.currentEpisode) {
    // Load the phone's currently playing episode paused so Play resumes it instead of skipping to queue #2.
    openEpisode(next.currentEpisode, { autoplay: false, stay: true });
  }
  switchToNewFilters();
}

function switchToNewFilters() {
  // The episode that's open has just been filtered, so it can start properly now, even if it couldn't before.
  if (player.hasNewFilters && ["unscanned", "error"].includes(engine.filterState)) {
    openEpisode(player.episode, { autoplay: false, stay: true });
  }
  if (player.episode) renderFilterState(engine.filterState); // It may be playing without them, and can switch now.
}

/**
 * Whether the open episode may make way for what another device played. Not in a tab nobody is looking at:
 * getting an episode ready can mean downloading it, and the phone may go through several.
 */
function canFollow() {
  return audioEl.paused && !document.hidden && !playingStationId && engine.filterState !== "preparing" && !scans.find(player.episode);
}

async function manualSync() {
  if (!syncLoop) return;
  const btn = $("syncNowBtn");
  const dBtn = $("dialogSyncBtn");
  btn.classList.add("spinning");
  btn.disabled = true;
  if (dBtn) dBtn.disabled = true;
  setSyncText("Syncing…");
  try {
    await syncLoop.pullAll();
    syncLoop.connectEvents();
    showToast("Up to date");
  } catch {
    showToast("Couldn't sync right now");
  } finally {
    btn.classList.remove("spinning");
    btn.disabled = false;
    if (dBtn) dBtn.disabled = false;
  }
}

function renderQueue({ animate = false } = {}) {
  const { queue, currentEpisode } = snapshot;
  $("queueCount").textContent = queue.length || "";
  if (!hasSynced) return;
  const curBox = $("currentPlayingBox");
  const showCur = currentEpisode && (!queue.length || !sameEpisode(currentEpisode, queue[0]));
  curBox.hidden = !showCur;
  if (showCur) {
    const html = `<div class="label">Currently playing</div>${episodeRow(currentEpisode, {
      attribute: "data-current",
      index: 0,
      art: true,
      always: true,
      details: [currentEpisode.showTitle, lengthText(currentEpisode)],
    })}`;
    setHtml(curBox, html);
  }
  const left = queue.reduce((sum, item) => sum + timeLeft(item), 0);
  $("queueTotal").textContent = queue.length ? [`${queue.length} ${queue.length === 1 ? "episode" : "episodes"}`, left ? `${formatLength(left)} left` : ""].filter(Boolean).join(" · ") : "The same list as on your phone.";
  const list = $("queueList");
  if (!list.dataset.dragging) {
    const html = queue
      .map((item, index) =>
        episodeRow(item, {
          attribute: "data-play",
          index,
          art: true,
          always: true,
          details: [item.showTitle, lengthText(item)],
          after: `<button class="icon-btn" data-remove="${index}" aria-label="Remove from Up Next" title="Remove">${ICON.close}</button>
            <button class="icon-btn grip" aria-label="Move. Drag, or use the up and down arrow keys" title="Drag to reorder">${ICON.grip}</button>`,
        })
      )
      .join("");
    const nothing = `<div class="empty"><p>Nothing in Up Next. Episodes you add here or on your phone show up in both places.</p><button class="btn primary" data-go="library">Browse your shows</button></div>`;
    setHtml(list, html || nothing, { animate });
  }
  renderSide({ animate });
}

/** What plays next, beside every page except Up Next itself. In a station, that's the station's own list. */
function renderSide({ animate = false } = {}) {
  const station = stationById(playingStationId);
  sideItems = comingUp(station ? stationEpisodes(station, (e) => isPlayed(e) && !isCurrent(e)) : snapshot.queue, isCurrent);
  document.body.classList.toggle("no-side", hasSynced && (tab === "queue" || !sideItems.length));
  if (!hasSynced) return;
  const left = sideItems.reduce((sum, item) => sum + timeLeft(item), 0);
  $("sideTitle").textContent = station ? station.name : "Up Next";
  $("sideTotal").textContent = left ? `${formatLength(left)} left` : "";
  const html = sideItems
    .map((item, index) => {
      const { percent, played } = progressOf(item);
      const filter = filterText(item, { always: true });
      return `<button class="side-item" data-play="${index}">
        ${artHtml(item.imageUrl, item.showTitle, coverHtml(item))}
        <span><span class="sub cut" style="display:block;">${escapeHtml(item.showTitle)}</span><strong>${escapeHtml(item.title || "Episode")}</strong></span>
        ${percent > 0 && !played ? `<span class="row-bar"><i style="width:${percent}%"></i></span>` : ""}
        <span class="side-meta"><span>${lengthText(item)}</span><span class="chip${filter === "Filtered" ? " ok" : ""}">${filter}</span></span></button>`;
    })
    .join("");
  setHtml($("sideList"), html, { animate });
}

function renderRail() {
  const shows = sortedShows(snapshot.subscriptions);
  $("railShows").hidden = !shows.length;
  setHtml(
    $("railShowList"),
    shows
      .map((s, i) => `<button class="show-item${tab === "library" && openShow?.feedUrl === s.feedUrl ? " active" : ""}" data-show="${i}">${artHtml(s.imageUrl, s.title)}<span class="cut">${escapeHtml(s.title || "Podcast")}</span></button>`)
      .join("")
  );
}

// ---- In Progress ----

/** The episode Up Next goes on from. A station goes on with its own episodes, so then it's the top of the list. */
const playingFromQueue = () => (stationById(playingStationId) ? null : player.episode);

/** Play next and Add to Up Next, for lists of episodes that may already be in Up Next. */
function queueButtons(episode, index) {
  const added = inQueue(episode);
  const isNext = added && sameEpisode(nextInQueue(snapshot.queue, playingFromQueue() ?? {}), episode);
  const next = !isNext ? "Play next" : stationById(playingStationId) ? "At the top of Up Next" : "Plays next";
  const last = added ? "In Up Next" : "Add to Up Next";
  return `<button class="icon-btn" data-next="${index}" ${isNext || isCurrent(episode) ? "disabled" : ""} aria-label="${next}" title="${next}">${ICON.playNext}</button>
    <button class="icon-btn${added ? " on" : ""}" data-add="${index}" ${added ? "disabled" : ""} aria-label="${last}" title="${last}">${added ? ICON.queued : ICON.add}</button>`;
}

function renderProgress({ animate = false } = {}) {
  started = inProgress(snapshot);
  $("progressCount").textContent = started.length || "";
  if (!hasSynced) return;
  const html = started
    .map((item, index) =>
      episodeRow(item, {
        attribute: "data-play",
        index,
        art: true,
        always: true,
        details: [item.showTitle, lengthText(item), formatDay(item.listenedAt)],
        after: `${queueButtons(item, index)}<button class="icon-btn" data-played="${index}" aria-label="Mark as played" title="Mark as played">${ICON.added}</button>`,
      })
    )
    .join("");
  setHtml($("progressList"), html || `<p class="empty">Nothing here yet. Episodes you've started show up here until you finish them.</p>`, { animate });
}

function markPlayed(episode) {
  const before = syncLoop?.findPlayback(episode);
  if (!before) return;
  const loop = syncLoop;
  const save = (record) =>
    loop.savePlayback(episode, { ...record, title: episode.title, showTitle: episode.showTitle, imageUrl: episode.imageUrl, listenedAt: Date.now() }).then((ok) => {
      if (!ok) showToast("Couldn't save that change. Check your connection.");
      return ok;
    });
  save({ ...before, played: true, positionMs: 0 }).then((ok) => {
    if (ok) showToast("Marked as played", "Undo", () => save(before));
  });
}

// ---- Stations ----

const tileHtml = (station, className = "art") => `<span class="${className} station-tile" style="--tint:${safeColor(station.accentColor)}">${ICON.station}</span>`;

function renderStations({ animate = false } = {}) {
  const { stations } = snapshot;
  $("stationCount").textContent = stations.length || "";
  if (!hasSynced) return;
  const html = stations
    .map((station, i) => {
      const next = stationEpisodes(station, isPlayed);
      const on = station.id === playingStationId;
      return `<div class="list-row station${on ? " current" : ""}"><button class="row-btn" data-station="${i}">${tileHtml(station)}
        <span class="row-text"><strong>${escapeHtml(station.name || "Station")}</strong><span class="sub">${next.length ? `Next: ${escapeHtml(next[0].title)}` : "Nothing to play right now"}</span></span></button>
        <button class="play-btn" data-tune="${i}" ${next.length ? "" : "disabled"} aria-label="Play ${escapeHtml(station.name)}">${ICON.play}</button></div>`;
    })
    .join("");
  setHtml($("stationList"), html || `<p class="empty">No stations yet. Make one on the Scanner in HushPod on your phone, and it'll show up here.</p>`, { animate });

  const station = stationById(openStationId);
  $("stationsHome").hidden = Boolean(station);
  $("stationPage").hidden = !station;
  if (!station) return;
  const list = stationEpisodes(station, isPlayed);
  setHtml(
    $("stationHead"),
    `${tileHtml(station, "art big")}<div><h1>${escapeHtml(station.name)}</h1><p class="sub">${list.length ? `The next ${list.length === 1 ? "episode" : `${list.length} episodes`} this station would play on your phone.` : "Nothing to play right now. Your phone adds episodes as they come out."}</p>
      ${station.ownFilters ? `<p class="sub">This station uses its own filters.</p>` : ""}
      ${list.length ? `<div class="tools"><button class="btn primary" data-tune-open>Play station</button></div>` : ""}</div>`
  );
  setHtml(
    $("stationEpisodes"),
    list.map((item, index) => episodeRow(item, { attribute: "data-play", index, art: true, always: true, details: [item.showTitle, lengthText(item)] })).join("")
  );
}

function openStation(id) {
  openStationId = id;
  renderStations();
}

function playStation(station, index = 0, from = null) {
  const episode = station && stationEpisodes(station, isPlayed)[index];
  if (episode) openEpisode(episode, { from });
}

// ---- Library ----

const countText = (n) => `${n} ${n === 1 ? "show" : "shows"}`;

function showCard(show, index) {
  const going = started.filter((e) => e.feedUrl === show.feedUrl).length;
  return `<button class="lib-card" data-show="${index}" draggable="true">${artHtml(show.imageUrl, show.title)}<span><strong>${escapeHtml(show.title || "Podcast")}</strong><span class="sub cut">${going ? `${going} in progress` : escapeHtml(show.author || "")}</span></span></button>`;
}

function renderLibrary({ animate = false } = {}) {
  if (!hasSynced) return;
  const folder = snapshot.folders.find((f) => f.id === openFolderId);
  const total = snapshot.subscriptions.length;
  if (openFolderId && !folder) {
    openFolderId = null; // Deleted on the phone while it was open.
    if (!$("folderPage").hidden) openLibrary();
  }
  $("libraryTotal").textContent = [countText(total), snapshot.folders.length ? `${snapshot.folders.length} ${snapshot.folders.length === 1 ? "folder" : "folders"}` : ""].filter(Boolean).join(" · ");
  const typed = $("librarySearch").value;
  cards = libraryCards(snapshot, typed);
  const html =
    cards.folders
      .map(({ folder: f, shows }, i) => `<button class="lib-card" data-folder="${i}">${mosaicHtml(shows, folderColor(f))}<span><strong>${escapeHtml(f.name || "Folder")}</strong><span class="sub">${countText(shows.length)}</span></span></button>`)
      .join("") + cards.shows.map(showCard).join("");
  const none = typed.trim() && total
    ? `<div class="empty"><p>None of your shows match “${escapeHtml(typed.trim())}”.</p><button class="btn primary" data-find>Look for it in all podcasts</button></div>`
    : `<div class="empty"><p>No shows yet. Add one, and it'll appear on your phone too.</p><button class="btn primary" data-find>Add a show</button></div>`;
  setHtml($("libraryList"), html || none, { animate });
  if (!folder) return;
  const shows = showsIn(folder, snapshot);
  setHtml(
    $("folderHead"),
    `${mosaicHtml(shows, folderColor(folder), "art big")}<div><h1>${escapeHtml(folder.name)}</h1><p class="sub">${countText(shows.length)}</p><div class="tools"><button class="btn" data-edit-folder>Edit folder</button></div></div>`
  );
  setHtml($("folderShows"), shows.map(showCard).join("") || `<p class="empty">This folder is empty. Drag a show onto it in your library, or open a show and choose Add to folder.</p>`);
}

/** Shows one part of the library: everything, one folder, or the search for new shows. */
function openLibrary({ folder = null, adding = false } = {}) {
  openShow = null;
  openEpisodes = [];
  openFolderId = folder && snapshot.folders.some((f) => f.id === folder) ? folder : null;
  $("showPage").hidden = true;
  $("searchPage").hidden = !adding;
  $("folderPage").hidden = !openFolderId || adding;
  $("libraryHome").hidden = Boolean(openFolderId) || adding;
  renderLibrary();
}

function findShows(text = "") {
  openLibrary({ adding: true });
  goTo("library");
  $("podcastSearchInput").value = text;
  results = [];
  setHtml($("searchResults"), "");
  $("podcastSearchInput").focus();
  if (text) searchPodcasts();
}

/** Saves folders here and on the phone. Shows the change at once and puts it back if it can't be saved. */
async function saveFolders(changed, { deleted = false } = {}) {
  const loop = syncLoop;
  if (!loop || !changed.length) return true;
  const before = snapshot;
  const without = snapshot.folders.filter((f) => !changed.some((c) => c.id === f.id));
  snapshot = { ...snapshot, folders: (deleted ? without : [...without, ...changed]).sort((a, b) => (a.sortOrder ?? 0) - (b.sortOrder ?? 0)) };
  renderLibrary();
  if (openShow) renderShowHead();
  try {
    for (const folder of changed) await loop.pushRecord("folder", folder.id, folder, { deleted });
    return true;
  } catch {
    if (loop === syncLoop) {
      snapshot = { ...snapshot, folders: before.folders };
      renderSnapshot(loop.snapshot());
      showToast("Couldn't save that change. Check your connection.");
    }
    return false;
  }
}

async function moveToFolder(show, folderId) {
  const old = snapshot.folders;
  const changed = moveShow(old, show.feedUrl, folderId);
  if (!changed.length || !(await saveFolders(changed))) return;
  const folder = old.find((f) => f.id === folderId);
  showToast(folder ? `Moved to ${folder.name}` : "Taken out of its folder", "Undo", () => saveFolders(old.filter((f) => changed.some((c) => c.id === f.id))));
}

function openFolderDialog(folder, forShow = null) {
  editedFolder = folder;
  folderForShow = forShow;
  $("folderTitle").textContent = folder ? "Edit folder" : "New folder";
  $("folderName").value = folder?.name ?? "";
  $("deleteFolderBtn").hidden = !folder;
  const at = folder ? FOLDER_COLORS.indexOf(folderColor(folder)) : snapshot.folders.length % FOLDER_COLORS.length;
  $("folderColors").innerHTML = FOLDER_COLORS.map((c, i) => `<label class="swatch" style="--tint:${c}"><input type="radio" name="color" value="${i}" aria-label="Color ${i + 1}"${i === at ? " checked" : ""} /></label>`).join("");
  $("folderDialog").showModal();
}

async function submitFolder() {
  const name = $("folderName").value.trim();
  if (!name) return;
  const colorIndex = Number(new FormData($("folderForm")).get("color")) || 0;
  $("folderDialog").close();
  if (editedFolder) {
    const latest = snapshot.folders.find((f) => f.id === editedFolder.id);
    if (latest) await saveFolders([{ ...latest, name, colorIndex }]);
    return;
  }
  const folder = newFolder(snapshot.folders, name, colorIndex);
  const show = folderForShow;
  const changed = show ? moveShow([...snapshot.folders, folder], show.feedUrl, folder.id) : [folder];
  if (await saveFolders(changed)) showToast(show ? `Moved to ${name}` : `${name} is ready. Drag shows onto it to fill it.`);
}

async function deleteFolder() {
  const folder = snapshot.folders.find((f) => f.id === editedFolder?.id);
  $("folderDialog").close();
  if (!folder || !(await confirmFirst(`Delete ${folder.name}?`, "Its shows stay in your library. The folder goes from your phone too.", "Delete"))) return;
  openLibrary();
  goTo("library");
  if (await saveFolders([folder], { deleted: true })) showToast(`Deleted ${folder.name}`, "Undo", () => saveFolders([folder]));
}

function openMoveDialog(show) {
  if (!snapshot.folders.length) return openFolderDialog(null, show);
  movedShow = show;
  const now = folderOf(snapshot.folders, show.feedUrl)?.id ?? "";
  $("moveShow").textContent = show.title;
  $("moveChoices").innerHTML = [{ id: "", name: "No folder" }, ...snapshot.folders]
    .map((f) => `<label class="choice"><i${f.id ? ` style="--tint:${folderColor(f)}"` : ""}></i><span class="cut" style="flex:1;">${escapeHtml(f.name)}</span><input type="radio" name="folder" value="${escapeHtml(f.id)}"${f.id === now ? " checked" : ""} /></label>`)
    .join("");
  $("moveDialog").showModal();
}

/** Drag a show onto a folder to put it there. */
function connectDragging() {
  let dragged = null;
  const list = $("libraryList");
  const folderAt = (e) => (dragged ? e.target.closest?.("[data-folder]") : null);
  const mark = (card) => list.querySelectorAll(".drop").forEach((c) => c !== card && c.classList.remove("drop"));
  list.addEventListener("dragstart", (e) => {
    const card = e.target.closest?.("[data-show]");
    dragged = card ? cards.shows[Number(card.dataset.show)] : null;
    if (!dragged) return;
    e.dataTransfer.effectAllowed = "move";
    e.dataTransfer.setData("text/plain", dragged.title || "");
    e.dataTransfer.setDragImage(card.querySelector(".art"), 40, 40);
    setTimeout(() => dragged && card.classList.add("dragging")); // After the browser has copied the picture.
  });
  list.addEventListener("dragover", (e) => {
    const card = folderAt(e);
    mark(card);
    if (!card) return;
    e.preventDefault();
    card.classList.add("drop");
  });
  list.addEventListener("drop", (e) => {
    const card = folderAt(e);
    if (!card) return;
    e.preventDefault();
    moveToFolder(dragged, cards.folders[Number(card.dataset.folder)].folder.id);
  });
  list.addEventListener("dragend", () => {
    dragged = null;
    list.querySelector(".dragging")?.classList.remove("dragging");
    mark(null);
  });
}

// ---- Changing Up Next ----

/** Shows the change at once, then saves it. `build` runs again on the newest list if the phone changed it too. */
function changeQueue(build) {
  if (!syncLoop) return;
  const loop = syncLoop;
  snapshot = { ...snapshot, queue: build(snapshot.queue) };
  renderQueue();
  queueChanges++;
  queueWork = queueWork
    .then(() => loop.pushQueueWithReapply(build))
    .catch(() => false)
    .then((saved) => {
      queueChanges--;
      if (loop !== syncLoop) return;
      if (!saved) showToast("Couldn't save that change. Check your connection.");
      if (!queueChanges) renderSnapshot(loop.snapshot());
    });
}

function moveInQueue(from, to, beforeRedraw = () => {}) {
  const item = snapshot.queue[from];
  const target = snapshot.queue[to];
  if (!item || !target) return beforeRedraw();
  redrawSliding($("queueList"), () => {
    beforeRedraw();
    // By episode, not by position: the list may have changed on the phone meanwhile.
    changeQueue((items) => {
      const at = items.findIndex((x) => sameEpisode(x, item));
      const goal = items.findIndex((x) => sameEpisode(x, target));
      if (at < 0 || goal < 0) return items;
      const copy = [...items];
      copy.splice(goal, 0, ...copy.splice(at, 1));
      return copy;
    });
  });
}

function removeFromQueue(index) {
  const item = snapshot.queue[index];
  if (!item) return;
  redrawSliding($("queueList"), () => changeQueue((items) => items.filter((x) => !sameEpisode(x, item))));
  showToast("Removed from Up Next", "Undo", () => {
    redrawSliding($("queueList"), () =>
      changeQueue((items) => (items.some((x) => sameEpisode(x, item)) ? items : [...items.slice(0, index), item, ...items.slice(index)]))
    );
  });
}

/** Adds an episode to the end of Up Next. With `next`, it plays after this one instead, also if it's in the list already. */
function addToQueue(episode, { next = false } = {}) {
  if (inQueue(episode) && !next) return;
  const { guid, feedUrl, title, showTitle, audioUrl, imageUrl, durationMs } = episode;
  const scan = syncLoop?.findSegments(episode);
  const item = { episodeId: 0, guid, feedUrl, title, showTitle, audioUrl, imageUrl: imageUrl || "", durationMs: durationMs || 0, fileSha256: null, scanned: Boolean(scan) };
  const playing = playingFromQueue();
  changeQueue((items) => (next ? withNext(items, item, playing) : items.some((x) => sameEpisode(x, item)) ? items : [...items, item]));
  showToast(!next ? "Added to Up Next" : stationById(playingStationId) ? "Added to the top of Up Next" : "Plays next");
  if (openShow) renderEpisodes();
  renderProgress();
  renderFilterState(engine.filterState);
}

function playNext(finished) {
  const station = stationById(playingStationId);
  const next = station ? nextInStation(station, finished, isPlayed) : nextInQueue(snapshot.queue, finished);
  if (inQueue(finished)) changeQueue((items) => items.filter((item) => !sameEpisode(item, finished)));
  syncLoop?.setCurrentEpisode(null).catch(() => {}); // Or the other devices would offer it again.
  if (next) openEpisode(next, { stay: true });
}

// ---- Filtering in the cloud ----

/** Stations with filters of their own are left to the phone, and it has to have sent its filters first. */
function canFilterHere(episode) {
  return Boolean(syncLoop && planInfo(entitlement).active && episode?.audioUrl && !filtersOf(episode) && filtersFor(snapshot.filterProfile, episode.feedUrl));
}

/** Asks first, with the hours it takes and the hours there are. */
async function askToFilter() {
  const episode = player.episode;
  if (!episode || scans.find(episode)) return;
  $("filterHereBtn").disabled = true;
  await loadPlan(); // Another device may have used some.
  $("filterHereBtn").disabled = false;
  if (!isCurrent(episode)) return;
  const length = Number.isFinite(audioEl.duration) ? audioEl.duration * 1000 : episode.durationMs;
  const offer = filterOffer({
    durationMs: length,
    remainingSeconds: entitlement?.remainingSeconds,
    phoneIsFree: ["phone", "computer"].includes(snapshot.filterProfile?.filtersOn),
    queued: inQueue(episode),
    brokenWords: unusableWords(snapshot.filterProfile),
  });
  // With nothing left to use, there's nothing to ask: the cloud says whether it can still do this one.
  if (!offer.canFilter && (await filterHere(episode, { quiet: true }))) return;
  $("filterDialogTitle").textContent = offer.title;
  $("filterDialogEpisode").textContent = episode.title || "";
  $("hoursNeeded").textContent = offer.needed;
  $("hoursHave").textContent = offer.have;
  $("filterDialogText").textContent = offer.text;
  $("filterDialogPhone").textContent = offer.phone;
  $("filterDialogPhone").hidden = !offer.phone;
  $("filterOnPhoneBtn").hidden = !offer.canAdd;
  $("filterYes").hidden = !offer.canFilter;
  $("filterYes").textContent = offer.action;
  $("filterCancelBtn").textContent = offer.canFilter ? "Cancel" : "Close";
  $("filterDialog").showModal();
}

async function filterHere(episode, { quiet = false } = {}) {
  try {
    // The feed says which language it's in and whether it has a transcript, as it does for the phone.
    const url = subscriptionTo(episode.feedUrl)?.currentFeedUrl || episode.feedUrl;
    const feed = await loadFeed(url, episode.feedUrl).catch(() => null);
    const listed = feed?.episodes.find((e) => e.guid === episode.guid);
    await scans.start({ ...listed, ...episode, language: listed?.language ?? feed?.episodes[0]?.language });
    return true;
  } catch (err) {
    if (!quiet || err?.status !== 402) showToast(scanProblem(err));
    return Boolean(quiet) && err?.status !== 402; // Something else went wrong, and that has been said.
  }
}

function onScanChange(episode) {
  if (isCurrent(episode)) renderFilterState(engine.filterState);
  const running = scans.find(episode);
  if (running?.percent) return; // The lists only say whether it's being filtered.
  renderQueue();
  renderProgress();
  if (openShow) renderEpisodes();
}

function onScanDone(episode, error) {
  loadPlan();
  if (error) return showToast(`${episode.title || "Episode"}: ${scanProblem(error)}`);
  if (!isCurrent(episode)) return showToast(`${episode.title || "Your episode"} is ready with filters`, "Play", () => openEpisode(episode));
  sayFiltersReady();
}

/** For an episode that's already playing without them. On the player page, the box above the player says so. */
function sayFiltersReady() {
  if (player.hasNewFilters && engine.filterState === "unfiltered" && !$("tab-player").offsetParent) showToast(FILTERS_READY, "Use filters", useNewFilters);
}

function useNewFilters() {
  if (player.hasNewFilters) openEpisode(player.episode, { stay: true, autoplay: !audioEl.paused });
}

// ---- Shows ----

function loadFeed(url, feedUrl) {
  const kept = feeds.get(url);
  if (kept && Date.now() - kept.at < FEED_KEPT_MS) return kept.feed;
  const feed = api.fetchRss(url).then(({ data }) => parseFeed(data.xml, feedUrl));
  feeds.set(url, { at: Date.now(), feed });
  feed.catch(() => feeds.delete(url));
  return feed;
}

async function openShowPage(show, from = null, { remember = true } = {}) {
  openShow = { ...show };
  openEpisodes = [];
  episodesShown = EPISODES_AT_ONCE;
  $("episodeSearch").value = "";
  $("episodeOrder").value = oldestFirst.has(show.feedUrl) ? "oldest" : "newest";
  const opened = openShow;
  await flyArt(from, () => $("showHead").querySelector(".art"), () => {
    if (openShow !== opened) return;
    for (const id of ["libraryHome", "folderPage", "searchPage"]) $(id).hidden = true;
    $("showPage").hidden = false;
    const folder = snapshot.folders.find((f) => f.id === openFolderId);
    $("showBackBtn").textContent = `← ${folder?.name ?? "Library"}`;
    renderShowHead();
    $("episodeTools").hidden = true;
    setHtml($("episodeList"), `<div class="skeleton"></div>`.repeat(6));
    goTo("library", { remember });
  });
  try {
    const feed = await loadFeed(show.currentFeedUrl || show.feedUrl, show.feedUrl);
    if (openShow !== opened) return;
    openEpisodes = feed.episodes;
    openShow.about = new DOMParser().parseFromString(feed.about, "text/html").body.textContent.trim();
    if (!openShow.imageUrl) openShow.imageUrl = feed.imageUrl;
    renderShowHead();
    renderEpisodes({ animate: true });
  } catch {
    if (openShow === opened) setHtml($("episodeList"), `<div class="empty"><p>This show couldn't be loaded.</p><button class="btn" data-retry>Try again</button></div>`);
  }
}

function renderShowHead() {
  const subscribed = Boolean(subscriptionTo(openShow.feedUrl));
  const folder = folderOf(snapshot.folders, openShow.feedUrl);
  setHtml(
    $("showHead"),
    `${artHtml(openShow.imageUrl, openShow.title, "", "art big")}<div><h1>${escapeHtml(openShow.title || "Podcast")}</h1><p class="sub">${escapeHtml(openShow.author || "")}</p>
      ${openShow.about ? `<p class="sub about">${escapeHtml(openShow.about)}</p>` : ""}
      <div class="tools"><button class="btn${subscribed ? "" : " primary"}" id="subscribeBtn">${subscribed ? "Unsubscribe" : "Subscribe"}</button>
      ${subscribed ? `<button class="btn" data-move-show>${folder ? `Folder: ${escapeHtml(folder.name)}` : "Add to folder"}</button>` : ""}</div></div>`
  );
}

function renderEpisodes({ animate = false } = {}) {
  if (!openEpisodes.length && !animate) return;
  const typed = $("episodeSearch").value.trim();
  listedEpisodes = findEpisodes(openEpisodes, { typed, oldestFirst: $("episodeOrder").value === "oldest" });
  $("episodeTools").hidden = openEpisodes.length < 2;
  $("episodeCount").textContent = typed ? `${listedEpisodes.length} found` : `${openEpisodes.length} episodes`;
  const rows = listedEpisodes.slice(0, episodesShown).map((episode, index) =>
    episodeRow(episode, {
      attribute: "data-episode",
      index,
      details: [formatDay(episode.publishedAt), lengthText(episode)],
      after: queueButtons(episode, index),
    })
  );
  const more = listedEpisodes.length > episodesShown ? `<button class="btn more" data-more>Show more</button>` : "";
  const nothing = typed ? `No episode titles match “${escapeHtml(typed)}”.` : "This show has no episodes yet.";
  setHtml($("episodeList"), rows.join("") + more || `<p class="empty">${nothing}</p>`, { animate });
}

async function toggleSubscription() {
  const show = openShow;
  if (!show || !syncLoop) return;
  const btn = $("subscribeBtn");
  const old = subscriptionTo(show.feedUrl);
  if (old && !(await confirmFirst(`Unsubscribe from ${show.title || "this show"}?`, "It'll be removed from your phone too.", "Unsubscribe"))) return;
  btn.disabled = true;
  try {
    if (old) await syncLoop.pushRecord("subscription", show.feedUrl, { feedUrl: show.feedUrl }, { deleted: true });
    else await subscribe(show);
    showToast(old ? `Unsubscribed from ${show.title}` : `Subscribed to ${show.title}`, old ? "Undo" : "", old ? () => subscribe(old).catch(() => showToast("Couldn't subscribe. Try again.")) : null);
  } catch {
    showToast("That didn't work. Check your connection and try again.");
  } finally {
    btn.disabled = false;
  }
}

function subscribe({ feedUrl, title, author, imageUrl }) {
  return syncLoop.pushRecord("subscription", feedUrl, { schema_version: 1, feedUrl, title, author: author || "", imageUrl: imageUrl || "", subscribedAt: Date.now() });
}

let results = [];
async function searchPodcasts() {
  const query = $("podcastSearchInput").value.trim();
  if (query.length < 2) return;
  setHtml($("searchResults"), `<div class="skeleton"></div>`.repeat(4));
  const stillWanted = () => !$("searchPage").hidden && $("podcastSearchInput").value.trim() === query;
  try {
    if (/^https?:\/\//i.test(query)) {
      const feed = await loadFeed(query, query);
      results = [{ feedUrl: query, title: feed.title, author: "", imageUrl: feed.imageUrl }];
    } else {
      const { data } = await api.searchPodcasts(query);
      results = (data.results || []).map((r) => ({ feedUrl: r.feedUrl, title: r.title, author: r.author, imageUrl: r.artworkUrl || "" }));
    }
    if (stillWanted()) renderResults({ animate: true });
  } catch {
    const text = /^https?:/i.test(query) ? "That address doesn't have a podcast feed we can read." : "Search isn't working right now. Try again in a moment.";
    if (stillWanted()) setHtml($("searchResults"), `<p class="empty">${text}</p>`);
  }
}

function renderResults({ animate = false } = {}) {
  const html = results
    .map((show, i) => {
      const has = Boolean(subscriptionTo(show.feedUrl));
      return `<div class="list-row"><button class="row-btn" data-result="${i}">${artHtml(show.imageUrl, show.title)}<span class="row-text"><strong>${escapeHtml(show.title)}</strong><span class="sub">${escapeHtml(show.author)}</span></span></button>
        <button class="btn${has ? "" : " primary"}" data-subscribe="${i}" ${has ? "disabled" : ""}>${has ? "Subscribed" : "Subscribe"}</button></div>`;
    })
    .join("");
  setHtml($("searchResults"), html || `<p class="empty">No shows found. Try another name.</p>`, { animate });
}

// ---- Playing ----

async function openEpisode(episode, { autoplay = true, stay = false, from = null, followed = false } = {}) {
  if (autoplay) usedAt = Date.now();
  engine.unlock();
  const sameFilters = filtersOf(player.episode) === filtersOf(episode);
  playingStationId = episode.stationId ?? null;
  if (isCurrent(episode) && sameFilters && engine.hasAudio && !stay) {
    player.episode = { ...player.episode, stationId: episode.stationId };
    renderStationChip();
    renderSide();
    flyArt(from, $("epArt"), () => goTo("player"));
    if (audioEl.paused && (engine.filterState !== "unscanned" || player.playsUnfiltered)) player.play();
    return;
  }
  if (!isCurrent(episode)) $("skipToast").classList.remove("show"); // Its button is about the last one.
  let opening;
  const start = () => {
    opening = player.open(episode, { autoplay });
    if (!stay) goTo("player");
    renderQueue();
    renderProgress();
    renderStations();
    if (openShow) renderEpisodes();
  };
  if (stay) start();
  else await flyArt(from, $("epArt"), start);
  loadNotes(episode);
  const ready = await opening;
  if (isCurrent(episode)) {
    const syncedChaps = syncedChaptersFor(episode);
    if (syncedChaps.length) showChapters(syncedChaps);
    loadEpisodeTranscript(episode);
  }
  if (ready && autoplay && isCurrent(episode)) {
    syncLoop?.setCurrentEpisode(episode).catch(() => {});
  }
  const at = engine.lastTimeSec;
  if (followed && isCurrent(episode)) {
    showToast(["Picked up where you left off", at > 0 ? formatTime(at) : ""].filter(Boolean).join(" · "));
  } else if (ready && isCurrent(episode) && at > 60 && !$("skipToast").classList.contains("show")) {
    showToast(`Picking up at ${formatTime(at)}`, "Start over", () => {
      audioEl.currentTime = 0;
    });
  }
}

function syncedChaptersFor(episode) {
  const raw = syncLoop?.findSegments(episode)?.chapters;
  if (!Array.isArray(raw) || !raw.length) return [];
  const alignment = isCurrent(episode) ? player.loaded?.alignment : null;
  return raw
    .filter((c) => Number.isFinite(c?.start_ms) && typeof c?.title === "string" && c.title.trim())
    .map((c) => ({
      seconds: (alignment ? phoneToBrowserMs(alignment, c.start_ms) : c.start_ms) / 1000,
      title: c.title.trim(),
    }));
}

async function loadEpisodeTranscript(episode) {
  const reqId = ++transcriptReqId;
  transcriptCues = [];
  activeCueIndex = -1;
  renderPanels();
  const scan = syncLoop?.findSegments(episode);
  if (!scan?.file_sha256 || !syncLoop?.keys) return;
  const result = await loadTranscript(scan.file_sha256, {
    api,
    keys: syncLoop.keys,
    alignment: player.loaded?.alignment || null,
  }).catch(() => null);
  if (reqId !== transcriptReqId || !isCurrent(episode) || !result?.cues?.length) return;
  transcriptCues = result.cues;
  transcriptFollow = true;
  renderTranscript();
  renderPanels();
}

function renderTranscript() {
  if (!transcriptCues.length) {
    setHtml($("transcriptList"), "");
    return;
  }
  const q = $("transcriptSearch").value.trim().toLowerCase();
  let lastSpeaker = "";
  const html = transcriptLines(transcriptCues, engine.segments, engine)
    .map(({ cue: i, skipped }) => {
      if (skipped) return q ? "" : `<div class="skipped-line"><span class="time">${formatTime(skipped.start_ms / 1000)}</span>${skippedLine(skipped)}</div>`;
      const cue = transcriptCues[i];
      const text = formatCueText(cue, engine.segments, engine.filterWords);
      const speaker = speakerName(cue);
      if (q && !`${speaker}\n${text}`.toLowerCase().includes(q)) return "";
      const label = speaker && speaker !== lastSpeaker ? `<span class="speaker">${speaker}</span>` : "";
      lastSpeaker = speaker;
      const shown = escapeHtml(text).replaceAll(HIDDEN_WORD, `<span class="hidden-word">${wordsAre(cue)}</span>`);
      return `<button class="cue${i === activeCueIndex ? " now" : ""}" data-cue="${i}"><span class="time">${formatTime(cue.startSec)}</span><span>${label}${shown}</span></button>`;
    })
    .join("");
  setHtml($("transcriptList"), html || `<p class="empty" style="margin:8px;">No matching lines.</p>`);
  renderBackToNow();
}

/** "bleeped", "muted" and so on, for the filtered words of a line. */
function wordsAre(cue) {
  const word = engine.segments.find((s) => segmentKind(s) === "word" && s.end_ms > cue.startSec * 1000 - 200 && s.start_ms < cue.endSec * 1000 + 200);
  return word ? wordActionName(word, engine.wordMode).toLowerCase() : "filtered";
}

function markTranscriptCue() {
  if (!transcriptCues.length || $("panel-transcript").hidden) return;
  const now = engine.hasAudio ? audioEl.currentTime : -1;
  const idx = now >= 0 ? transcriptCues.findLastIndex((c) => now >= c.startSec) : -1;
  if (idx === activeCueIndex) return;
  activeCueIndex = idx;
  const list = $("transcriptList");
  list.querySelector(".cue.now")?.classList.remove("now");
  list.querySelector(`.cue[data-cue="${idx}"]`)?.classList.add("now");
  followTranscript();
}

/** Keeps the line being spoken in view. Only the list moves, never the page. */
function followTranscript({ glide = true } = {}) {
  const list = $("transcriptList");
  const line = list.querySelector(".cue.now");
  if (line && transcriptFollow && !$("transcriptSearch").value && list.clientHeight) {
    list.scrollTo({ top: line.offsetTop - list.clientHeight / 3, behavior: glide && !calm() ? "smooth" : "auto" });
  }
  renderBackToNow();
}

function setFollow(on) {
  transcriptFollow = on;
  followTranscript();
}

/** Only once you've scrolled away from what's playing. */
function renderBackToNow() {
  $("backToNowBtn").classList.toggle("show", !transcriptFollow && !$("transcriptSearch").value && Boolean($("transcriptList").querySelector(".cue.now")));
}

/** One panel at a time under the player. Panels with nothing in them have no tab. */
function renderPanels() {
  const has = {
    transcript: transcriptCues.length > 0 && engine.filterState === "matched", // Its times and hidden words need the filters.
    notes: $("notes").childElementCount > 0,
    chapters: chapters.length > 0 && narrow.matches, // They have a place of their own beside the panel on wider screens.
    filtered: $("filteredList").childElementCount > 0,
  };
  const open = has[panelWanted] ? panelWanted : Object.keys(has).find((name) => has[name]);
  for (const name of Object.keys(has)) {
    const button = $(`tab-${name}`);
    button.hidden = !has[name];
    button.setAttribute("aria-selected", String(name === open));
    button.tabIndex = name === open ? 0 : -1;
    $(`panel-${name}`).hidden = name !== open;
  }
  $("panel").hidden = !open;
  $("transcriptSearch").hidden = open !== "transcript";
  $("chaptersCard").hidden = !chapters.length || narrow.matches;
  $("episodeInfo").classList.toggle("two", Boolean(open) && !$("chaptersCard").hidden);
  if (open === "transcript") followTranscript({ glide: false });
}

function openPanel(name) {
  panelWanted = name;
  renderPanels();
  markTranscriptCue();
}

function renderEpisode(episode) {
  setArt($("epArt"), episode.imageUrl, episode.showTitle);
  setArt($("miniArt"), episode.imageUrl, episode.showTitle);
  setMood(episode.imageUrl);
  setHtml($("wave"), waveHtml(episode.guid));
  setHtml($("waveDone"), waveHtml(episode.guid));
  $("epShow").textContent = episode.showTitle || "";
  $("epDay").textContent = "";
  $("epTitle").textContent = episode.title || "Episode";
  $("miniTitle").textContent = episode.title || "Episode";
  $("nowPlaying").hidden = false;
  $("nothingPlaying").hidden = true;
  $("notes").replaceChildren();
  $("transcriptSearch").value = "";
  transcriptCues = [];
  activeCueIndex = -1;
  showChapters(syncedChaptersFor(episode));
  renderStationChip();
  document.title = `${episode.title || "Episode"} · HushPod`;
  renderMini();
  renderTime();
}

/** Lights the page with the artwork. It's a blurred copy, so pictures from any site can be used. */
function setMood(url) {
  const src = secureUrl(url);
  if ($("mood").dataset.src === src && $("mood").childElementCount) return;
  $("mood").dataset.src = src;
  $("mood").replaceChildren();
  if (!src) return;
  const img = new Image();
  img.alt = "";
  img.referrerPolicy = "no-referrer";
  img.src = src;
  $("mood").append(img);
}

function renderStationChip() {
  const station = stationById(playingStationId);
  $("stationChip").hidden = !station;
  $("stationChip").textContent = station ? `Station: ${station.name}` : "";
}

async function loadNotes(episode) {
  const url = subscriptionTo(episode.feedUrl)?.currentFeedUrl || episode.feedUrl;
  const feed = episode.notes === undefined ? await loadFeed(url, episode.feedUrl).catch(() => null) : { episodes: [episode] };
  if (!isCurrent(episode)) return;
  const found = feed?.episodes.find((e) => e.guid === episode.guid);
  $("epDay").textContent = found?.publishedAt ? `· ${formatDay(found.publishedAt)}` : "";
  renderNotes(found?.notes, $("notes"), seekTo);
  $("notes").scrollTop = 0;
  const lines = [...$("notes").children];
  const listed = chaptersIn(lines.map((p) => p.textContent));
  const syncedChaps = syncedChaptersFor(episode);
  if (syncedChaps.length) {
    showChapters(syncedChaps);
    return;
  }
  let list = found?.chaptersUrl ? await loadChapters(found.chaptersUrl) : [];
  if (!isCurrent(episode)) return;
  if (!list.length && listed.length) {
    list = listed;
    // They have a card of their own now, so take them out of the notes, along with a heading like "In this episode:".
    const before = lines[listed[0].line - 1];
    if (before && /:$/.test(before.textContent.trim())) before.remove();
    listed.forEach((c) => lines[c.line].remove());
  }
  showChapters(list);
}

async function loadChapters(url) {
  try {
    const resp = await fetch(url, { credentials: "omit", referrerPolicy: "no-referrer", signal: AbortSignal.timeout(8000) });
    return resp.ok ? readChapters(await resp.json()) : [];
  } catch {
    return []; // Many hosts don't let other sites read this file. The notes may list them too.
  }
}

function showChapters(list) {
  chapters = list;
  const html = list.map((c, i) => `<button class="chapter" data-chapter="${i}"><span class="time">${formatTime(c.seconds)}</span><span>${escapeHtml(c.title)}</span></button>`).join("");
  document.querySelectorAll(".chapters").forEach((el) => setHtml(el, html));
  renderPanels();
  renderChapterTicks();
  markChapter();
}

function renderChapterTicks() {
  const el = $("chapTicks");
  const known = Number.isFinite(audioEl.duration) && audioEl.duration > 0;
  if (!known || !chapters.length) {
    setHtml(el, "");
    return;
  }
  const ticks = chapters
    .filter((c) => c.seconds > 1 && c.seconds < audioEl.duration - 1)
    .map((c) => `<i class="chap-tick" style="left:${((c.seconds / audioEl.duration) * 100).toFixed(3)}%"></i>`)
    .join("");
  setHtml(el, ticks);
}

function markChapter(seconds = audioEl.currentTime) {
  const now = engine.hasAudio ? chapters.findLastIndex((c) => seconds >= c.seconds) : -1;
  $("chapterNow").textContent = chapters[now]?.title ?? "";
  document.querySelectorAll(".chapters").forEach((list) => [...list.children].forEach((el, i) => el.classList.toggle("now", i === now)));
}

function setMessage(text) {
  statusText = text;
  renderFilterState(engine.filterState);
}

function renderFilterState(state) {
  const episode = player?.episode;
  if (!episode) return;
  const busy = state === "preparing";
  const unfiltered = state === "unscanned" && engine.hasAudio && !player.playsUnfiltered;
  const onItsWay = Boolean(episode.scanned) && !syncLoop?.findSegments(episode); // Called the same in the lists.
  const badge = $("filterBadge");
  badge.hidden = busy;
  const { text: label, ok } = filterBadge(state, { skipAds: engine.skipAds, filterWords: engine.filterWords, almostReady: player.almostReady || onItsWay });
  badge.className = `chip${ok ? " ok" : ""}`;
  badge.textContent = label;

  const scan = scans.find(episode);
  // Switching stops the sound for a moment, so offer it instead of cutting in.
  const canSwitch = state === "unfiltered" && player.hasNewFilters;
  const notFiltered = player.loaded?.state === "unscanned" && engine.hasAudio && !canSwitch;
  // Don't offer to spend cloud hours while the phone is about to send the filters. They usually take seconds.
  const canFilter = notFiltered && !scan && !player.almostReady && canFilterHere(episode);
  const status = canSwitch ? FILTERS_READY : scan && !busy ? "Filtering this episode…" : statusText || (canFilter && !busy ? "This episode is playing without filters." : "");
  $("playerStatus").textContent = status;
  $("message").hidden = !status;
  $("messageSpinner").hidden = !busy;
  $("useFiltersBtn").hidden = !canSwitch;
  $("filterHereBtn").hidden = !canFilter;
  $("playUnfilteredBtn").hidden = !unfiltered;
  $("addForFilterBtn").hidden = !(unfiltered && !scan && !syncLoop?.findSegments(episode) && !inQueue(episode) && syncLoop);
  $("addForFilterBtn").classList.toggle("primary", !canFilter);
  $("scanBar").hidden = !scan || busy;
  $("scanBar").setAttribute("aria-valuenow", String(scan?.percent ?? 0));
  $("scanBar").style.setProperty("--done", `${scan?.percent ?? 0}%`);
  const sub = scan && !busy ? "This can take a few minutes. You can close this page, and it'll carry on." : canFilter && entitlement ? hoursLeft(entitlement) : "";
  $("noticeSub").textContent = sub;
  $("noticeSub").hidden = !sub;
  document.querySelectorAll(".play-btn").forEach((btn) => (btn.disabled = busy || state === "error"));
  document.querySelectorAll("[data-jump]").forEach((btn) => (btn.disabled = !engine.hasAudio));
  renderMarks();
  renderTime();
  popout.render();
}

function renderMarks() {
  const on = engine.filterState === "matched" && Number.isFinite(audioEl.duration) && audioEl.duration > 0;
  const total = audioEl.duration * 1000;
  $("filterBar").hidden = engine.filterState !== "matched";
  syncFilterControls();
  const isDisabledKind = (kind) => (kind === "skip" && !engine.skipAds) || (kind === "word" && !engine.filterWords);
  setHtml(
    $("marks"),
    on
      ? engine.segments
          .filter(segmentKind)
          .map((s) => {
            const kind = segmentKind(s);
            const off = isDisabledKind(kind) ? " off" : "";
            return `<i class="seg ${kind}${off}" style="left:${((s.start_ms / total) * 100).toFixed(3)}%;width:${(((s.end_ms - s.start_ms) / total) * 100).toFixed(3)}%"></i>`;
          })
          .join("")
      : ""
  );
  const found = engine.filterState === "matched" ? engine.segments.filter(segmentKind) : [];
  const count = (kind) => found.filter((s) => segmentKind(s) === kind).length || "";
  $("adCount").textContent = count("skip");
  $("wordCount").textContent = count("word");
  setHtml(
    $("filteredList"),
    found
      .map((s) => {
        const { kind, time, action, name } = segmentLine(s, engine);
        return `<button class="seg-row" data-from="${s.start_ms}"><span class="time">${time}</span><span class="chip ${kind}">${action}</span><span>${escapeHtml(name)}</span></button>`;
      })
      .join("")
  );
  renderPanels();
  renderChapterTicks();
}

function syncFilterControls() {
  $("toggleSkipAds").setAttribute("aria-pressed", String(filterPrefs.skipAds));
  $("toggleFilterWords").setAttribute("aria-pressed", String(filterPrefs.filterWords));
  const { muteAction, muteSound } = snapshot.filterProfile ?? {};
  engine.setMuteSound(muteSound);
  const phoneMode = (muteAction === "bleep" && soundName(muteSound)) || MODE_NAMES[muteAction];
  $("phoneMode").textContent = phoneMode ? `${phoneMode}, right now` : "What you chose in the app";
  $("wordModeName").textContent = filterPrefs.wordMode === "match" ? (phoneMode ?? "Same as phone") : MODE_NAMES[filterPrefs.wordMode];
  $("wordMenu").querySelectorAll("[data-mode]").forEach((btn) => btn.setAttribute("aria-checked", String(btn.dataset.mode === filterPrefs.wordMode)));
}

function applyFilterPrefs(next) {
  filterPrefs = { ...filterPrefs, ...next };
  localStorage.setItem(FILTER_PREFS_KEY, JSON.stringify(filterPrefs));
  engine.setFilterPrefs(filterPrefs);
  renderFilterState(engine.filterState);
  syncFilterControls();
  renderTranscript();
  followTranscript({ glide: false });
}

/** How filtered words sound, beside the button that turns them on. */
function toggleWordMenu(open) {
  const menu = $("wordMenu");
  if (menu.hidden !== open) return;
  menu.hidden = !open;
  $("wordModeBtn").setAttribute("aria-expanded", String(open));
  if (open) menu.querySelector('[aria-checked="true"]')?.focus();
}

function connectWordMenu() {
  const menu = $("wordMenu");
  const button = $("wordModeBtn");
  button.addEventListener("click", () => toggleWordMenu(menu.hidden));
  menu.addEventListener("click", (e) => {
    const mode = e.target.closest("[data-mode]")?.dataset.mode;
    if (!mode) return;
    toggleWordMenu(false);
    button.focus();
    applyFilterPrefs({ wordMode: mode, filterWords: true });
  });
  menu.addEventListener("keydown", (e) => {
    const items = [...menu.querySelectorAll("[data-mode]")];
    const at = items.indexOf(document.activeElement);
    if (e.key === "ArrowDown" || e.key === "ArrowUp") items.at((at + (e.key === "ArrowDown" ? 1 : -1)) % items.length).focus();
    else if (e.key === "Escape") {
      toggleWordMenu(false);
      button.focus();
    } else return;
    e.preventDefault();
    e.stopPropagation();
  });
  // Clicking anywhere else, or tabbing away, closes it.
  document.addEventListener("pointerdown", (e) => !e.target.closest("#wordPill") && toggleWordMenu(false));
  $("wordPill").addEventListener("focusout", (e) => e.relatedTarget && !$("wordPill").contains(e.relatedTarget) && toggleWordMenu(false));
}

function seekTo(seconds) {
  if (!engine.hasAudio) return;
  audioEl.currentTime = seconds;
  setFollow(true);
  if (audioEl.paused) player.play();
}

function renderTime() {
  const { duration } = audioEl;
  const bar = $("seekBar");
  const known = engine.hasAudio && Number.isFinite(duration) && duration > 0;
  bar.disabled = !known;
  bar.max = known ? String(Math.floor(duration)) : "0";
  if (!dragging) bar.value = String(Math.floor(audioEl.currentTime || 0));
  const now = dragging ? Number(bar.value) : audioEl.currentTime || 0;
  const percent = known ? Math.min(100, (now / duration) * 100) : 0;
  $("timeline").style.setProperty("--at", percent);
  $("mini").style.setProperty("--at", percent);
  markChapter(now);
  markTranscriptCue();
  $("timeNow").textContent = formatTime(now);
  const total = known ? duration : (player.episode?.durationMs || NaN) / 1000;
  $("timeLeft").textContent = `${total > now ? "-" : ""}${formatTime(Math.max(0, total - now))}`;
  bar.setAttribute("aria-valuetext", known ? `${formatTime(now)} of ${formatTime(duration)}` : "");
  $("miniSub").textContent = [player.episode?.showTitle, known ? `${formatTime(duration - now)} left` : ""].filter(Boolean).join(" · ");
}

function renderPlaying() {
  const playing = !audioEl.paused;
  document.body.classList.toggle("playing", playing);
  document.querySelectorAll(".play-btn").forEach((btn) => btn.setAttribute("aria-label", playing ? "Pause" : "Play"));
}

function togglePlay() {
  if (!audioEl.paused) return engine.pause();
  player.play().then((started) => {
    if (started && player.episode) syncLoop?.setCurrentEpisode(player.episode).catch(() => {});
  });
  // The choice to play it anyway is only on Now Playing.
  if (engine.filterState === "unscanned" && tab !== "player") goTo("player");
}

function jump(seconds) {
  if (!engine.hasAudio) return;
  audioEl.currentTime = Math.max(0, Math.min(audioEl.duration || Infinity, audioEl.currentTime + seconds));
  document.querySelectorAll(`[data-jump="${seconds}"]`).forEach(spinArrow);
  popout.spin(seconds);
  renderTime();
}

/** Words are cut too fast to be worth a message; only longer parts get one. */
function showSkip(segment) {
  if (segment.action !== "skip") return;
  const line = $("timeline");
  line.classList.add("hop");
  setTimeout(() => line.classList.remove("hop"), 800);
  showToast(skippedText(segment), "Undo", () => engine.undoLastSkip());
}

/** Ads the phone wasn't sure about, or was told to ask about, play unless you skip them. */
let offered = null;
function offerSkip() {
  if (!engine.skipAds) return;
  const now = audioEl.currentTime * 1000;
  const ad = engine.filterState === "matched" && !audioEl.paused && engine.segments.find((s) => segmentKind(s) === "mark" && now >= s.start_ms && now < s.end_ms - 2000);
  if (!ad) offered = null;
  if (!ad || ad === offered) return;
  offered = ad;
  showToast("This may be an ad", "Skip it", () => {
    audioEl.currentTime = ad.end_ms / 1000;
  });
}

function setVolume(volume, muted = false) {
  engine.setVolume(volume, muted);
  const silent = muted || !volume;
  $("volume").value = silent ? 0 : volume;
  $("volumeBox").classList.toggle("off", silent);
  $("muteBtn").setAttribute("aria-pressed", String(silent));
  $("muteBtn").title = silent ? "Turn the sound on (M)" : "Mute (M)";
}

function toggleMute() {
  const silent = engine.muted || !engine.volume;
  // Turned all the way down, there's no earlier level to go back to.
  setVolume(engine.volume || 0.5, !silent);
  showToast(silent ? "Sound on" : "Muted");
}

function showTip(e) {
  const line = $("timeline");
  const tip = $("tip");
  if ($("seekBar").disabled) return;
  const box = line.getBoundingClientRect();
  const share = Math.max(0, Math.min(1, (e.clientX - box.left) / box.width));
  const seconds = share * audioEl.duration;
  const slack = (audioEl.duration * 1000 * 3) / box.width; // A few pixels, so thin marks can be found.
  const under =
    engine.filterState === "matched" && engine.segments.find((s) => segmentKind(s) && seconds * 1000 >= s.start_ms - slack && seconds * 1000 <= s.end_ms + slack);
  const chap = !under && chapters.length ? chapters.findLast((c) => seconds >= c.seconds) : null;
  const extra = under ? segmentName(under) : chap?.title || "";
  tip.textContent = extra ? `${formatTime(seconds)} · ${extra}` : formatTime(seconds);
  const half = tip.offsetWidth / 2;
  tip.style.left = `${Math.max(half, Math.min(box.width - half, share * box.width))}px`;
  tip.classList.add("show");
}

// ---- Messages and dialogs ----

function showToast(text, label = "", action = null) {
  const ms = label ? 9000 : 3500;
  const el = $("skipToast");
  clearTimeout(toastTimer);
  $("toastText").textContent = text;
  $("toastBtn").textContent = label;
  $("toastBtn").hidden = !label;
  el.classList.toggle("plain", !label);
  toastAction = action;
  el.classList.add("show");
  toastTimer = setTimeout(hideToast, ms);
}

function hideToast() {
  clearTimeout(toastTimer);
  $("skipToast").classList.remove("show");
  toastAction = null;
}

function confirmFirst(title, text, action) {
  const dialog = $("confirmDialog");
  $("confirmTitle").textContent = title;
  $("confirmText").textContent = text;
  $("confirmYes").textContent = action;
  dialog.returnValue = "";
  dialog.showModal();
  return new Promise((resolve) => dialog.addEventListener("close", () => resolve(dialog.returnValue === "yes"), { once: true }));
}

function openDeviceDialog() {
  $("deviceName").value = session?.deviceName || detectBrowserName();
  $("deviceNote").textContent = "";
  $("deviceSync").textContent = syncText;
  $("themeSelect").value = localStorage.getItem("hp_theme") || "dark";
  $("playRightAway").checked = player.playRightAway;
  $("deviceDialog").showModal();
  loadPlan();
}

async function saveDeviceName() {
  const name = $("deviceName").value.trim();
  if (!name || !session) return;
  if (name !== session.deviceName) {
    try {
      const { data } = await api.renameDevice(session.deviceId, name);
      saveSession({ ...session, deviceName: data.deviceName });
    } catch {
      $("deviceNote").textContent = "Couldn't save the name. Try again.";
      return;
    }
  }
  $("deviceDialog").close();
}

async function unlink() {
  $("deviceDialog").close();
  if (!(await confirmFirst("Unlink this browser?", "Your shows stay on your phone. To use HushPod here again, you'll need to scan a new code.", "Unlink"))) return;
  engine.pause();
  player.savePosition();
  if (session) await api.revokeDevice(session.deviceId).catch(() => {});
  leavePlayer();
  startPairing();
}

// ---- Start ----

function connectPage() {
  const on = (id, event, handler) => $(id).addEventListener(event, handler);
  const pick = (id, attribute, handler) =>
    on(id, "click", (e) => {
      const btn = e.target.closest(`[${attribute}]`);
      if (btn) handler(Number(btn.getAttribute(attribute)), btn);
    });

  on("pairForm", "submit", (e) => {
    e.preventDefault();
    submitPairingCode();
  });
  on("pairCodeInput", "input", (e) => {
    const digits = e.target.value.replace(/\D/g, "").slice(0, 6);
    e.target.value = digits;
    $("codeBoxes").classList.remove("wrong");
    drawCode();
    if (digits.length === 6) submitPairingCode();
  });
  on("newCodeBtn", "click", () => startPairing());
  on("copyCodeBtn", "click", copyPairingCode);
  on("stayBtn", "click", () => {
    localStorage.setItem("hp_stay_in_browser", "1");
    startPairing();
  });

  document.querySelectorAll(".nav-item[data-tab]").forEach((btn) =>
    btn.addEventListener("click", () => {
      const next = btn.dataset.tab;
      if (next === "library") {
        $("librarySearch").value = "";
        openLibrary();
      }
      if (next === "stations") openStation(null);
      if (next === "player") flyArt($("miniArt"), $("epArt"), () => goTo("player"));
      else if (tab === "player") flyArt($("epArt"), $("miniArt"), () => goTo(next));
      else goTo(next);
    })
  );
  for (const id of ["miniOpen", "miniPlayerBtn"]) on(id, "click", openPlayer);
  new IntersectionObserver(
    ([entry]) => {
      controlsAway = tab === "player" && !entry.isIntersecting;
      renderMini();
    },
    { root: $("stage") }
  ).observe($("transport"));
  on("settingsBtn", "click", openDeviceDialog);
  on("themeSelect", "change", (e) => {
    localStorage.setItem("hp_theme", e.target.value);
    window.dispatchEvent(new Event("hp-theme"));
  });
  player.playRightAway = localStorage.getItem(PLAY_RIGHT_AWAY_KEY) === "1";
  on("playRightAway", "change", (e) => {
    player.playRightAway = e.target.checked;
    localStorage.setItem(PLAY_RIGHT_AWAY_KEY, e.target.checked ? "1" : "0");
    if (player.playsUnfiltered) statusText = ""; // It said to wait.
    renderFilterState(engine.filterState);
  });
  on("deviceForm", "submit", (e) => {
    e.preventDefault();
    saveDeviceName();
  });
  on("unlinkBtn", "click", unlink);
  on("syncNowBtn", "click", manualSync);
  on("dialogSyncBtn", "click", manualSync);
  on("toggleSkipAds", "click", () => applyFilterPrefs({ skipAds: !filterPrefs.skipAds }));
  on("toggleFilterWords", "click", () => applyFilterPrefs({ filterWords: !filterPrefs.filterWords }));
  connectWordMenu();
  engine.setFilterPrefs(filterPrefs);
  syncFilterControls();
  pick("currentPlayingBox", "data-current", (_i, btn) => {
    if (snapshot.currentEpisode) openEpisode(snapshot.currentEpisode, { from: btn.querySelector(".art") });
  });
  pick("transcriptList", "data-cue", (i) => transcriptCues[i] && seekTo(transcriptCues[i].startSec));
  on("transcriptSearch", "input", () => {
    renderTranscript();
    followTranscript({ glide: false });
  });
  on("backToNowBtn", "click", () => setFollow(true));
  // Reading somewhere else: leave the list where it was put.
  for (const event of ["wheel", "touchmove"]) $("transcriptList").addEventListener(event, () => setFollow(false), { passive: true });
  on("transcriptList", "pointerdown", (e) => e.target === e.currentTarget && setFollow(false)); // The scrollbar.
  on("transcriptList", "keydown", (e) => ["PageUp", "PageDown", "Home", "End"].includes(e.key) && setFollow(false));

  const tabs = document.querySelector('.tabs [role="tablist"]');
  tabs.addEventListener("click", (e) => {
    const button = e.target.closest("[data-panel]");
    if (button) openPanel(button.dataset.panel);
  });
  tabs.addEventListener("keydown", (e) => {
    if (e.key !== "ArrowLeft" && e.key !== "ArrowRight") return;
    const shown = [...tabs.children].filter((b) => !b.hidden);
    const next = shown.at((shown.indexOf(document.activeElement) + (e.key === "ArrowRight" ? 1 : -1)) % shown.length);
    openPanel(next.dataset.panel);
    next.focus();
    e.preventDefault();
    e.stopPropagation(); // Elsewhere the arrows jump in the episode.
  });
  narrow.addEventListener("change", renderPanels);
  document.querySelectorAll("dialog [data-close]").forEach((btn) => btn.addEventListener("click", () => btn.closest("dialog").close()));
  on("confirmYes", "click", () => $("confirmDialog").close("yes"));

  const playRow = (i, btn) => snapshot.queue[i] && openEpisode(snapshot.queue[i], { from: btn.querySelector(".art") });
  pick("queueList", "data-play", playRow);
  pick("sideList", "data-play", (i, btn) => sideItems[i] && openEpisode(sideItems[i], { from: btn.querySelector(".art") }));
  pick("progressList", "data-play", (i, btn) => started[i] && openEpisode(started[i], { from: btn.querySelector(".art") }));
  pick("progressList", "data-played", (i) => markPlayed(started[i]));
  pick("progressList", "data-add", (i) => addToQueue(started[i]));
  pick("progressList", "data-next", (i) => addToQueue(started[i], { next: true }));
  pick("queueList", "data-remove", removeFromQueue);
  pick("queueList", "data-go", () => goTo("library"));
  makeSortable($("queueList"), moveInQueue);
  pick("railShowList", "data-show", (i, btn) => {
    openFolderId = null;
    openShowPage(sortedShows(snapshot.subscriptions)[i], btn.querySelector(".art"));
  });
  pick("stationList", "data-station", (i) => {
    openStation(snapshot.stations[i].id);
    goTo("stations");
  });
  pick("stationList", "data-tune", (i, btn) => playStation(snapshot.stations[i], 0, btn.closest(".list-row").querySelector(".art")));
  pick("stationHead", "data-tune-open", () => playStation(stationById(openStationId), 0, $("stationHead").querySelector(".art")));
  pick("stationEpisodes", "data-play", (i, btn) => playStation(stationById(openStationId), i, btn.querySelector(".art")));
  pick("libraryList", "data-show", (i, btn) => openShowPage(cards.shows[i], btn.querySelector(".art")));
  pick("libraryList", "data-folder", (i, btn) => {
    const { id } = cards.folders[i].folder;
    flyArt(btn.querySelector(".art"), () => $("folderHead").querySelector(".art"), () => {
      openLibrary({ folder: id });
      goTo("library");
    });
  });
  pick("folderShows", "data-show", (i, btn) => openShowPage(showsIn(snapshot.folders.find((f) => f.id === openFolderId), snapshot)[i], btn.querySelector(".art")));
  pick("libraryList", "data-find", () => findShows($("librarySearch").value.trim()));
  pick("folderHead", "data-edit-folder", () => openFolderDialog(snapshot.folders.find((f) => f.id === openFolderId)));
  connectDragging();
  on("newFolderBtn", "click", () => openFolderDialog(null));
  on("addShowBtn", "click", () => findShows());
  on("folderForm", "submit", (e) => {
    e.preventDefault();
    submitFolder();
  });
  on("deleteFolderBtn", "click", deleteFolder);
  on("moveForm", "submit", (e) => {
    e.preventDefault();
    $("moveDialog").close();
    moveToFolder(movedShow, new FormData(e.target).get("folder") || null);
  });
  on("moveNewBtn", "click", () => {
    $("moveDialog").close();
    openFolderDialog(null, movedShow);
  });
  document.querySelectorAll("[data-back]").forEach((btn) =>
    btn.addEventListener("click", () => {
      if (btn.dataset.back === "stations") openStation(null);
      else openLibrary();
      goTo(btn.dataset.back);
    })
  );
  on("librarySearch", "input", () => renderLibrary());
  on("searchForm", "submit", (e) => {
    e.preventDefault();
    searchPodcasts();
  });
  pick("searchResults", "data-result", (i, btn) => openShowPage(results[i], btn.querySelector(".art")));
  pick("searchResults", "data-subscribe", async (i, btn) => {
    btn.disabled = true;
    btn.textContent = "Subscribing…";
    await subscribe(results[i]).catch(() => showToast("Couldn't subscribe. Check your connection and try again."));
    renderResults();
  });
  on("showBackBtn", "click", () => {
    openLibrary({ folder: openFolderId });
    goTo("library");
  });
  window.addEventListener("popstate", (e) => returnTo(e.state));
  on("epShow", "click", () => {
    const { feedUrl, showTitle, imageUrl } = player.episode;
    openFolderId = null;
    openShowPage(subscriptionTo(feedUrl) ?? { feedUrl, title: showTitle, imageUrl }, $("epArt"));
  });
  on("goToQueueBtn", "click", () => goTo("queue"));
  on("showHead", "click", (e) => {
    if (e.target.closest("#subscribeBtn")) toggleSubscription();
    else if (e.target.closest("[data-move-show]")) openMoveDialog(openShow);
  });
  pick("episodeList", "data-episode", (i, btn) => openEpisode({ ...listedEpisodes[i], showTitle: listedEpisodes[i].showTitle || openShow.title }, { from: btn.querySelector(".art") ?? $("showHead").querySelector(".art") }));
  pick("episodeList", "data-add", (i) => addToQueue(listedEpisodes[i]));
  pick("episodeList", "data-next", (i) => addToQueue(listedEpisodes[i], { next: true }));
  pick("episodeList", "data-more", () => {
    const at = episodesShown;
    episodesShown += EPISODES_AT_ONCE;
    renderEpisodes();
    $("episodeList").children[at]?.querySelector(".row-btn").focus({ preventScroll: true }); // The button that was pressed has moved down.
  });
  const listAgain = () => {
    episodesShown = EPISODES_AT_ONCE;
    renderEpisodes();
  };
  on("episodeSearch", "input", listAgain);
  on("episodeOrder", "change", (e) => {
    if (e.target.value === "oldest") oldestFirst.add(openShow.feedUrl);
    else oldestFirst.delete(openShow.feedUrl);
    listAgain();
  });
  pick("episodeList", "data-retry", () => openShowPage(openShow));

  document.querySelectorAll(".play-btn").forEach((btn) => {
    btn.innerHTML = ICON.playPause;
    btn.addEventListener("click", togglePlay);
  });
  document.querySelectorAll("[data-jump]").forEach((btn) => {
    btn.innerHTML = btn.dataset.jump < 0 ? ICON.back : ICON.ahead;
    btn.addEventListener("click", () => jump(Number(btn.dataset.jump)));
  });
  on("useFiltersBtn", "click", useNewFilters);
  on("filterHereBtn", "click", askToFilter);
  on("filterYes", "click", () => {
    $("filterDialog").close();
    filterHere(player.episode);
  });
  on("filterOnPhoneBtn", "click", () => {
    $("filterDialog").close();
    addToQueue(player.episode);
  });
  on("playUnfilteredBtn", "click", () => player.play({ userChoseUnfiltered: true }));
  on("addForFilterBtn", "click", () => {
    addToQueue(player.episode);
    setMessage("Added to Up Next. This page will be ready once your phone has filtered it.");
  });
  pick("episodeInfo", "data-chapter", (i) => seekTo(chapters[i].seconds));
  // Start a few seconds early, so you can hear what happens there.
  pick("filteredList", "data-from", (ms) => seekTo(Math.max(0, ms / 1000 - 4)));
  const volume = $("volume");
  const savedVolume = Number(localStorage.getItem("hp_volume") ?? 1);
  setVolume(savedVolume >= 0 && savedVolume <= 1 ? savedVolume : 1);
  volume.addEventListener("input", () => {
    setVolume(Number(volume.value));
    localStorage.setItem("hp_volume", volume.value);
  });
  on("muteBtn", "click", toggleMute);
  on("toastBtn", "click", () => {
    const action = toastAction;
    hideToast();
    action?.();
  });

  const seek = $("seekBar");
  const endDrag = () => {
    dragging = false;
    $("timeline").classList.remove("drag");
    renderTime();
  };
  seek.addEventListener("pointerdown", () => {
    dragging = true;
    $("timeline").classList.add("drag");
  });
  seek.addEventListener("input", () => {
    if (dragging) renderTime();
  });
  seek.addEventListener("change", () => {
    audioEl.currentTime = Number(seek.value);
    endDrag();
  });
  seek.addEventListener("pointerup", () => setTimeout(endDrag));
  seek.addEventListener("pointercancel", endDrag);
  on("timeline", "pointermove", showTip);
  on("timeline", "pointerleave", () => $("tip").classList.remove("show"));

  const speed = $("speedSelect");
  const setSpeed = (rate) => {
    // Choosing an episode reloads the element, which would put the speed back to normal.
    audioEl.defaultPlaybackRate = rate;
    audioEl.playbackRate = rate;
  };
  const savedSpeed = localStorage.getItem("hp_speed");
  if ([...speed.options].some((o) => o.value === savedSpeed)) {
    speed.value = savedSpeed;
    setSpeed(Number(savedSpeed));
  }
  speed.addEventListener("change", () => {
    setSpeed(Number(speed.value));
    localStorage.setItem("hp_speed", speed.value);
  });

  audioEl.addEventListener("timeupdate", () => {
    renderTime();
    offerSkip();
  });
  for (const event of ["durationchange", "emptied"]) {
    audioEl.addEventListener(event, () => {
      renderMarks();
      renderTime();
    });
  }
  for (const event of ["play", "pause", "emptied", "ended"]) audioEl.addEventListener(event, renderPlaying);
  for (const event of ["play", "pause"]) audioEl.addEventListener(event, () => (usedAt = Date.now()));

  const stepSpeed = (dir) => {
    const next = Math.max(0, Math.min(speed.options.length - 1, speed.selectedIndex + dir));
    if (next === speed.selectedIndex) return;
    speed.selectedIndex = next;
    setSpeed(Number(speed.value));
    localStorage.setItem("hp_speed", speed.value);
    showToast(`Speed ${speed.value}×`);
  };

  on("shortcutsBtn", "click", () => $("shortcutsDialog").showModal());
  $("pipBtn").hidden = !Popout.supported;
  on("pipBtn", "click", () => popout.open().catch(() => showToast("Couldn't open the small player.")));

  document.addEventListener("keydown", (e) => {
    if (e.metaKey || e.ctrlKey || e.altKey || !session) return;
    const at = (selector) => e.target.closest?.(selector);
    if (at("input:not([type=range]), select, textarea, [contenteditable]")) return;
    const key = e.key.toLowerCase();
    const shortcuts = $("shortcutsDialog");
    if (key === "?" && !e.repeat && (shortcuts.open || !document.querySelector("dialog[open]"))) {
      if (shortcuts.open) shortcuts.close();
      else shortcuts.showModal();
      e.preventDefault();
      return;
    }
    if (!player.episode || document.querySelector("dialog[open]")) return;
    // Space presses a button, and the arrows move a slider.
    if (key === " " && at("button, a, summary")) return;
    if (key.startsWith("arrow") && at("input")) return;
    if (key === " " || key === "k") !e.repeat && togglePlay();
    else if (key === "arrowleft") jump(-15);
    else if (key === "arrowright") jump(30);
    else if (key === "[") stepSpeed(-1);
    else if (key === "]") stepSpeed(1);
    else if (key === "m") !e.repeat && toggleMute();
    else return;
    e.preventDefault();
  });
  // A picture that doesn't load leaves the show's letter in its place.
  document.addEventListener("error", (e) => e.target.tagName === "IMG" && e.target.remove(), true);
  document.addEventListener("visibilitychange", () => {
    if (document.hidden) {
      player.savePosition();
    } else if (syncLoop && navigator.onLine) {
      syncLoop.pullAll().catch(() => {});
      syncLoop.connectEvents();
    }
  });
  window.addEventListener("focus", () => {
    if (syncLoop && navigator.onLine) {
      syncLoop.pullAll().catch(() => {});
      syncLoop.connectEvents();
    }
  });

  const showOffline = () => {
    $("offlineBanner").hidden = navigator.onLine;
    if (navigator.onLine && syncLoop) {
      syncLoop.pullAll().catch(() => {});
      syncLoop.connectEvents();
    }
  };
  window.addEventListener("online", showOffline);
  window.addEventListener("offline", showOffline);
  showOffline();
}

connectPage();
// A phone can't scan its own screen, so copying the link comes first there.
if (phone) $("copyCodeBtn").textContent = "HushPod on this phone? Copy the link";
if ("serviceWorker" in navigator) navigator.serviceWorker.register("./sw.js").catch(() => {});
const saved = loadSavedSession();
const keys = saved && (await loadSyncKeys().catch(() => null));
if (saved && keys) {
  saveSession(saved);
  showView("player");
  prepareSync(keys);
  if (history.state) returnTo(history.state);
  else rememberPlace();
} else {
  saveSession(null);
  const app = appFor(phone);
  if (app && !localStorage.getItem("hp_stay_in_browser")) offerApp(app);
  else startPairing();
}
