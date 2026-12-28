// HushPod Web Player — reads the episodes out of a podcast feed.

const ITUNES = "http://www.itunes.com/dtds/podcast-1.0.dtd";

function text(parent, name) {
  for (const el of parent.children) if (el.localName === name && !el.namespaceURI) return el.textContent.trim();
  return "";
}

/** Feeds put the full notes in content:encoded, and often a shorter version in description. */
function notes(item) {
  const full = Array.from(item.children).find((el) => el.localName === "encoded" && el.namespaceURI);
  return full?.textContent.trim() || text(item, "description") || itunes(item, "summary")?.textContent.trim() || "";
}

function itunes(parent, name) {
  return Array.from(parent.children).find((el) => el.localName === name && el.namespaceURI?.toLowerCase() === ITUNES);
}

export function parseDurationMs(raw) {
  const parts = String(raw || "").trim().split(":").map(Number);
  if (parts.length === 0 || parts.length > 3 || parts.some((n) => !Number.isFinite(n) || n < 0)) return 0;
  return Math.round(parts.reduce((total, n) => total * 60 + n, 0) * 1000);
}

const PODCASTING_20 = new Set(["https://podcastindex.org/namespace/1.0", "https://github.com/podcastindex-org/podcast-namespace/blob/main/docs/1.0.md"]);

function chaptersUrl(item) {
  const el = Array.from(item.children).find((c) => c.localName === "chapters" && PODCASTING_20.has(c.namespaceURI?.toLowerCase()));
  const url = el?.getAttribute("url") || "";
  return /^https:/i.test(url) ? url : "";
}

export function parseFeed(xml, feedUrl, parser = new DOMParser()) {
  const doc = parser.parseFromString(xml, "text/xml");
  const channel = doc.getElementsByTagName("channel")[0];
  if (!channel || doc.getElementsByTagName("parsererror").length) throw new Error("This show's feed couldn't be read.");
  const showTitle = text(channel, "title");
  const showImage = itunes(channel, "image")?.getAttribute("href") || "";
  const episodes = [];
  for (const item of channel.getElementsByTagName("item")) {
    const enclosure = Array.from(item.children).find(
      (el) => el.localName === "enclosure" && /^https?:/i.test(el.getAttribute("url") || "")
    );
    if (!enclosure || /^video\//i.test(enclosure.getAttribute("type") || "")) continue;
    const audioUrl = enclosure.getAttribute("url");
    episodes.push({
      feedUrl,
      guid: text(item, "guid") || audioUrl,
      title: text(item, "title") || "Episode",
      showTitle,
      audioUrl,
      imageUrl: itunes(item, "image")?.getAttribute("href") || showImage,
      durationMs: parseDurationMs(itunes(item, "duration")?.textContent),
      publishedAt: Date.parse(text(item, "pubDate")) || 0,
      notes: notes(item),
      chaptersUrl: chaptersUrl(item),
    });
  }
  episodes.sort((a, b) => b.publishedAt - a.publishedAt);
  const about = text(channel, "description") || itunes(channel, "summary")?.textContent.trim() || "";
  return { title: showTitle, imageUrl: showImage, about, episodes };
}
