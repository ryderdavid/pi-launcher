// Turns a page or a clipped note into plain blocks to read. It runs in a thread of its own, because a page can be made to be slow.
import { parentPort, Worker, workerData } from "node:worker_threads";

export type Block = { k: "h" | "p" | "q" | "li" | "code"; t: string } | { k: "img"; url: string; t: string };
export type Clean = { title: string | null; blocks: Block[]; words: number };

/** Who took a picture is noise in the middle of a text. */
const CREDIT = /^(?:(?:image|photo|picture)\s+)?credits?:\s.{0,100}$/i;
const line = (text: string): string => text.replace(/\s+/g, " ").trim();
const LONGEST = 6000;
const MOST = 1500;
export const wordsIn = (blocks: Block[]): number => blocks.reduce((sum, b) => sum + (b.k === "img" || b.k === "code" ? 0 : b.t.split(/\s+/).filter(Boolean).length), 0);

async function fromHtml(html: string, address: string): Promise<Clean> {
  const { parseHTML } = await import("linkedom");
  const { Readability } = await import("@mozilla/readability");
  const { document } = parseHTML(html) as any;
  const found = new Readability(document, { charThreshold: 300 }).parse();
  const blocks: Block[] = [];
  if (!found?.content) return { title: null, blocks, words: 0 };
  const root = (parseHTML(`<!doctype html><html><body>${found.content}</body></html>`) as any).document.body;
  const add = (k: "h" | "p" | "q" | "li" | "code", text: string) => { const t = k === "code" ? text.replace(/\t/g, "  ").trimEnd() : line(text); if (t.trim() && !(k === "p" && CREDIT.test(t))) blocks.push({ k, t: t.slice(0, LONGEST) }); };
  const picture = (node: any) => {
    const wide = Number(node.getAttribute("width") ?? 999);
    const from = node.getAttribute("src") || node.getAttribute("data-src") || node.getAttribute("srcset")?.split(/[\s,]+/)[0];
    if (!from || (wide > 0 && wide < 120)) return;
    try {
      const url = new URL(from, address);
      if (url.protocol === "https:" || url.protocol === "http:") blocks.push({ k: "img", url: url.href, t: line(node.closest?.("figure")?.querySelector("figcaption")?.textContent || node.getAttribute("alt") || "").slice(0, 300) });
    } catch {
      // Not an address.
    }
  };
  const INLINE = new Set(["A", "ABBR", "B", "BDI", "BDO", "CITE", "CODE", "DATA", "DEL", "DFN", "EM", "I", "INS", "KBD", "MARK", "Q", "S", "SAMP", "SMALL", "SPAN", "STRONG", "SUB", "SUP", "TIME", "U", "VAR", "WBR", "FONT", "LABEL"]);
  const walk = (node: any, k: "p" | "q" | "li", mark = ""): void => {
    let words = "";
    const done = () => { add(k, mark && words.trim() ? `${mark}${words}` : words); if (words.trim()) mark = ""; words = ""; };
    let n = 0;
    for (const child of [...node.childNodes]) {
      if (child.nodeType === 3) { words += child.textContent; continue; }
      if (child.nodeType !== 1) continue;
      const tag = child.tagName.toUpperCase();
      if (tag === "BR") { if (/\n\s*$/.test(words)) done(); else words += "\n"; continue; }
      if (INLINE.has(tag) && !child.querySelector?.("img,p,div,pre,ul,ol,h1,h2,h3")) { words += child.textContent; continue; }
      done();
      if (tag === "IMG") picture(child);
      else if (tag === "FIGCAPTION" || tag === "SCRIPT" || tag === "STYLE" || tag === "NOSCRIPT") continue;
      else if (/^H[1-6]$/.test(tag)) add("h", child.textContent);
      else if (tag === "PRE") add("code", child.textContent);
      else if (tag === "BLOCKQUOTE") walk(child, "q");
      else if (tag === "UL") for (const li of [...child.children]) walk(li, "li", "• ");
      else if (tag === "OL") for (const li of [...child.children]) walk(li, "li", `${++n}. `);
      else if (tag === "TR") add("p", [...child.children].map((cell: any) => line(cell.textContent)).filter(Boolean).join(" · "));
      else walk(child, k);
      if (blocks.length > MOST) return;
    }
    done();
  };
  walk(root, "p");
  const title = line(found.title ?? "") || null;
  // The title is shown above it already.
  if (blocks[0]?.k === "h" && title && blocks[0].t.toLowerCase() === title.toLowerCase()) blocks.shift();
  return { title, blocks: blocks.slice(0, MOST), words: wordsIn(blocks) };
}

const spoken = (text: string): string =>
  text.replace(/!\[[^\]]*\]\([^)]*\)/g, "").replace(/!\[\[[^\]]*\]\]/g, "").replace(/\[\[([^\]|]*)\|?([^\]]*)\]\]/g, (_all, name, shown) => shown || name).replace(/\[((?:[^[\]]|\[[^\]]*\])*)\]\([^)]*\)/g, "$1").replace(/<[^>]+>/g, "").replace(/(\*\*|__|~~|==)(.+?)\1/g, "$2").replace(/(^|\W)[*_](\S(?:.*?\S)?)[*_](?=\W|$)/g, "$1$2").replace(/`([^`]*)`/g, "$1").replace(/\\([\\`*_{}[\]()#+\-.!|<>~$])/g, "$1").replace(/\s\^[\w-]+$/, "");

export function fromMarkdown(source: string): Clean {
  const blocks: Block[] = [];
  let kind: "p" | "q" | "li" = "p";
  let words: string[] = [];
  let code: string[] | undefined;
  const flush = () => { const t = line(spoken(words.join(" "))); if (t) blocks.push({ k: kind, t: t.slice(0, LONGEST) }); words = []; kind = "p"; };
  for (const raw of source.replace(/^---\r?\n[\s\S]*?\r?\n---\r?\n/, "").split(/\r?\n/)) {
    if (blocks.length > MOST) break;
    if (/^\s*(```|~~~)/.test(raw)) {
      if (code) { if (code.join("").trim()) blocks.push({ k: "code", t: code.join("\n").slice(0, LONGEST) }); code = undefined; } else { flush(); code = []; }
      continue;
    }
    if (code) { code.push(raw); continue; }
    for (const m of raw.matchAll(/!\[([^\]]*)\]\((https?:\/\/[^\s)]+)[^)]*\)/g)) { flush(); blocks.push({ k: "img", url: m[2]!, t: line(m[1]!) }); }
    const head = /^#{1,6}\s+(.*)/.exec(raw);
    const item = /^\s*(?:([-*+])|(\d+)[.)])\s+(?:\[[ xX]\]\s+)?(.*)/.exec(raw);
    const quote = /^\s*>\s?(?:\[![^\]]*\][-+]?\s*)?(.*)/.exec(raw);
    if (!raw.trim() || /^\s*([-*_])(\s*\1){2,}\s*$/.test(raw)) flush();
    else if (head) { flush(); const t = line(spoken(head[1]!)); if (t) blocks.push({ k: "h", t }); }
    else if (item) { flush(); kind = "li"; words = [`${item[1] ? "•" : `${item[2]}.`} ${item[3]}`]; }
    else if (quote) { if (kind !== "q") { flush(); kind = "q"; } if (quote[1]!.trim()) words.push(quote[1]!); else { flush(); kind = "q"; } }
    else if (/^\s*\|/.test(raw)) { flush(); if (!/^[\s|:-]+$/.test(raw)) { words = [raw.split("|").map((cell) => cell.trim()).filter(Boolean).join(" · ")]; flush(); } }
    else words.push(raw.trim());
  }
  flush();
  if (code?.join("").trim()) blocks.push({ k: "code", t: code.join("\n").slice(0, LONGEST) });
  return { title: null, blocks, words: wordsIn(blocks) };
}

/** Cleans one page in its own thread, and gives up on one that takes too long. */
export function cleanPage(html: string, address: string, ms = 20_000): Promise<Clean> {
  const worker = new Worker(new URL(import.meta.url), { workerData: { html, address }, resourceLimits: { maxOldGenerationSizeMb: 512 }, env: {} });
  return new Promise<Clean>((done, fail) => {
    const timer = setTimeout(() => fail(new Error("The page took too long to read.")), ms);
    worker.once("message", (answer) => { clearTimeout(timer); "error" in answer ? fail(new Error(answer.error)) : done(answer); });
    worker.once("error", (error) => { clearTimeout(timer); fail(error); });
    worker.once("exit", () => { clearTimeout(timer); fail(new Error("The page could not be read.")); });
  }).finally(() => worker.terminate());
}
if (parentPort && workerData?.html !== undefined) {
  fromHtml(workerData.html, workerData.address).then((clean) => parentPort!.postMessage(clean), (error) => parentPort!.postMessage({ error: String(error?.message ?? error) }));
}
