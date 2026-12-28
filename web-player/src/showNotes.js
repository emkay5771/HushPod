// HushPod Web Player: shows an episode's notes. They come from the feed, so only text, links and
// line breaks are kept, and nothing from them is ever used as page code.

const BLOCKS = new Set(["P", "DIV", "LI", "H1", "H2", "H3", "H4", "H5", "H6", "BLOCKQUOTE", "UL", "OL", "TR"]);
const IGNORED = new Set(["SCRIPT", "STYLE", "IFRAME", "OBJECT", "TEMPLATE", "NOSCRIPT", "SVG", "FORM"]);
const TIME = /(?<![\d:])(?:(\d{1,2}):)?(\d{1,2}):([0-5]\d)(?![\d:])/g;

/** Splits text at times such as 1:02:03, as ["text", { label, seconds }, "text"]. */
export function splitTimes(text) {
  const out = [];
  let at = 0;
  for (const m of text.matchAll(TIME)) {
    if (m.index > at) out.push(text.slice(at, m.index));
    out.push({ label: m[0], seconds: Number(m[1] || 0) * 3600 + Number(m[2]) * 60 + Number(m[3]) });
    at = m.index + m[0].length;
  }
  if (at < text.length) out.push(text.slice(at));
  return out;
}

/** Fills `target` with the notes. Times become buttons that call onSeek(seconds). Returns false if there are none. */
export function renderNotes(raw, target, onSeek) {
  target.replaceChildren();
  const isHtml = /<\w+[^>]*>/.test(raw || "");
  const source = isHtml
    ? new DOMParser().parseFromString(raw, "text/html").body
    : Object.assign(document.createElement("div"), { textContent: raw || "" });
  let block = null;
  const add = (node) => {
    if (!block) {
      block = document.createElement("p");
      target.append(block);
    }
    block.append(node);
  };
  const addText = (text) => {
    for (const part of splitTimes(text)) {
      if (typeof part === "string") {
        if (block || part.trim()) add(document.createTextNode(part));
        continue;
      }
      const button = document.createElement("button");
      button.type = "button";
      button.className = "time-link";
      button.textContent = part.label;
      button.addEventListener("click", () => onSeek(part.seconds));
      add(button);
    }
  };
  const walk = (node) => {
    for (const child of node.childNodes) {
      if (child.nodeType === Node.TEXT_NODE) {
        if (isHtml) addText(child.data.replace(/\s+/g, " "));
        else {
          child.data.split(/\n/).forEach((line) => {
            block = null;
            addText(line);
          });
        }
      } else if (child.nodeType === Node.ELEMENT_NODE && !IGNORED.has(child.tagName.toUpperCase())) {
        if (child.tagName === "BR") {
          block = null;
        } else if (child.tagName === "A" && /^https?:\/\//i.test(child.getAttribute("href") || "")) {
          const link = document.createElement("a");
          link.href = child.getAttribute("href");
          link.target = "_blank";
          link.rel = "noopener noreferrer";
          link.textContent = child.textContent.trim() || link.href;
          add(link);
        } else if (BLOCKS.has(child.tagName)) {
          block = null;
          walk(child);
          block = null;
        } else walk(child);
      }
    }
  };
  walk(source);
  for (const p of [...target.children]) if (!p.textContent.trim()) p.remove();
  return target.childElementCount > 0;
}

/** Chapters from a podcast:chapters file, as [{ seconds, title }]. */
export function readChapters(json) {
  const list = Array.isArray(json?.chapters) ? json.chapters : [];
  return inOrder(
    list
      .filter((c) => c && c.toc !== false && Number.isFinite(c.startTime) && c.startTime >= 0)
      .map((c) => ({ seconds: c.startTime, title: String(c.title || "").trim() }))
  );
}

/** Notes often list chapters as lines that start with a time. Gives those lines, or [] when they aren't a list. */
export function chaptersIn(lines) {
  const found = [];
  lines.forEach((text, index) => {
    const m = /^[^\p{L}\d]*((?:\d{1,2}:)?\d{1,2}:[0-5]\d)(?![\d:])[^\p{L}\p{N}"'“‘¿¡]*(.+)$/u.exec(text.trim());
    const time = m && splitTimes(m[1])[0];
    if (time?.seconds >= 0) found.push({ seconds: time.seconds, title: m[2].trim(), line: index });
  });
  return inOrder(found);
}

function inOrder(chapters) {
  const titled = chapters.filter((c) => c.title);
  return titled.length >= 2 && titled.every((c, i) => !i || c.seconds > titled[i - 1].seconds) ? titled : [];
}
