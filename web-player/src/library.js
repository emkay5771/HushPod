// HushPod Web Player: how shows, folders and stations are arranged. No page code, so tests can run it.

/** The phone's folder colors, in its order. */
export const FOLDER_COLORS = ["#4A6572", "#7A4E48", "#4F6D5A", "#5D5378", "#7B6340", "#3E6375"];

export function folderColor(folder) {
  const n = FOLDER_COLORS.length;
  return FOLDER_COLORS[(((folder?.colorIndex | 0) % n) + n) % n];
}

/** Colors arrive in synced data and end up in the page's styles, so only a plain color gets through. */
export function safeColor(value, fallback = "#5EEAD4") {
  return /^#[0-9a-f]{6}$/i.test(value || "") ? value : fallback;
}

const sortName = (title) => String(title || "").replace(/^(the|a|an)\s+/i, "");
const byName = (a, b) => sortName(a.title ?? a.name).localeCompare(sortName(b.title ?? b.name));

export function sortedShows(subscriptions) {
  return [...subscriptions].sort(byName);
}

/** A show is in one folder at most. If two devices filed it at once, the first folder has it. */
export function folderOf(folders, feedUrl) {
  return folders.find((f) => f.feedUrls?.includes(feedUrl)) ?? null;
}

export function showsIn(folder, { folders, subscriptions }) {
  return sortedShows(subscriptions.filter((s) => folderOf(folders, s.feedUrl)?.id === folder.id));
}

/** The library as cards: folders, then the shows outside them. Searching looks inside folders too. */
export function libraryCards({ folders, subscriptions }, typed = "") {
  const text = typed.trim().toLowerCase();
  const found = (value) => String(value || "").toLowerCase().includes(text);
  return {
    folders: folders.filter((f) => !text || found(f.name)).map((folder) => ({ folder, shows: showsIn(folder, { folders, subscriptions }) })),
    shows: sortedShows(subscriptions.filter((s) => (text ? found(s.title) || found(s.author) : !folderOf(folders, s.feedUrl)))),
  };
}

/** The folders that change when a show moves to `folderId`, or out of its folder when that's null. */
export function moveShow(folders, feedUrl, folderId) {
  const changed = [];
  for (const folder of folders) {
    const urls = folder.feedUrls ?? [];
    const has = urls.includes(feedUrl);
    if (folder.id === folderId && !has) changed.push({ ...folder, feedUrls: [...urls, feedUrl] });
    if (folder.id !== folderId && has) changed.push({ ...folder, feedUrls: urls.filter((url) => url !== feedUrl) });
  }
  return changed;
}

export function newFolder(folders, name, colorIndex, id = crypto.randomUUID().slice(0, 8)) {
  return { schema_version: 1, id, name, colorIndex, sortOrder: Math.max(-1, ...folders.map((f) => f.sortOrder ?? 0)) + 1, feedUrls: [] };
}

/** What a station would still play. Each episode remembers its station, whose filters it's played with. */
export function stationEpisodes(station, isPlayed = () => false) {
  return (station.episodes ?? []).filter((e) => e?.guid && e.feedUrl && !isPlayed(e)).map((e) => ({ ...e, stationId: station.id }));
}

/** The episode after `finished`, or the first one left if the phone has changed the station meanwhile. */
export function nextInStation(station, finished, isPlayed) {
  const is = (e) => e.guid === finished.guid && e.feedUrl === finished.feedUrl;
  const all = station.episodes ?? [];
  const at = all.findIndex(is);
  const open = (list) => stationEpisodes({ ...station, episodes: list }, (e) => is(e) || isPlayed(e))[0];
  return open(all.slice(at + 1)) ?? null;
}

const STARTED_MS = 30_000;
const MAX_IN_PROGRESS = 50;

/** Episodes that were started and not finished, the latest first. */
export function inProgress({ playback, queue, stations, subscriptions }) {
  const known = [...queue, ...stations.flatMap((s) => s.episodes ?? [])];
  return playback
    .filter((p) => !p.played && p.positionMs > STARTED_MS && !(p.durationMs > 0 && p.positionMs > p.durationMs - STARTED_MS))
    .sort((a, b) => (b.listenedAt || 0) - (a.listenedAt || 0))
    .slice(0, MAX_IN_PROGRESS)
    .map((p) => {
      const seen = known.find((e) => e.guid === p.guid && e.feedUrl === p.feedUrl);
      const show = subscriptions.find((s) => s.feedUrl === p.feedUrl);
      return {
        guid: p.guid,
        feedUrl: p.feedUrl,
        audioUrl: p.audioUrl || seen?.audioUrl || "",
        title: p.title || seen?.title || "Episode",
        showTitle: p.showTitle || seen?.showTitle || show?.title || "",
        imageUrl: p.imageUrl || seen?.imageUrl || show?.imageUrl || "",
        durationMs: p.durationMs || seen?.durationMs || 0,
        listenedAt: p.listenedAt || 0,
      };
    });
}

/**
 * The Up Next episode to play after `finished`. The phone takes an episode out of the list while it's in Now
 * Playing, so one that isn't there is followed by the first in the list.
 */
export function nextInQueue(queue, finished) {
  return queue[queue.findIndex((e) => e.guid === finished.guid && e.feedUrl === finished.feedUrl) + 1] ?? null;
}

/** Up Next with `item` right after the one that's playing, or first when that one isn't in the list. */
export function withNext(queue, item, playing) {
  const same = (a, b) => a.guid === b?.guid && a.feedUrl === b?.feedUrl;
  if (same(item, playing)) return queue;
  const rest = queue.filter((e) => !same(e, item));
  const at = rest.findIndex((e) => same(e, playing)) + 1;
  return [...rest.slice(0, at), queue.find((e) => same(e, item)) ?? item, ...rest.slice(at)];
}

const plain = (text) => String(text || "").normalize("NFD").replace(/\p{M}/gu, "").toLowerCase();

/** A show's episodes with every typed word in the title, in any order. They come in newest first. */
export function findEpisodes(episodes, { typed = "", oldestFirst = false } = {}) {
  const words = plain(typed).split(/\s+/).filter(Boolean);
  const found = words.length ? episodes.filter((e) => words.every((word) => plain(e.title).includes(word))) : [...episodes];
  return oldestFirst ? found.reverse() : found;
}

/**
 * Whether another device has played a different episode since `open` was last used here. `usedAt` is when that was.
 */
export function playedElsewhere(open, usedAt, { currentEpisode, currentAt }) {
  if (!currentEpisode || (currentEpisode.guid === open.guid && currentEpisode.feedUrl === open.feedUrl)) return false;
  return currentAt > usedAt;
}

/** What's next in a list: the episodes after the one that's playing, or the rest of the list if it's the last. */
export function comingUp(list, isPlaying) {
  const at = list.findIndex(isPlaying);
  const after = list.slice(at + 1);
  return after.length ? after : list.filter((item) => !isPlaying(item));
}
