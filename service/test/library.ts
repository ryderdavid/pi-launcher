// An invented vault with a reading list in the owner's format, and invented pages for it.
import { mkdirSync, readFileSync, writeFileSync } from "node:fs";
import { join } from "node:path";
import type { Web } from "../src/reading.ts";
import { Refused } from "../src/tools/web.ts";

export const LIST = `---
title: Reading List
tags:
  - reading-list
updated: 2026-10-25
---

# Reading List

## Queue

##### 2026-11

- [ ] [Stretch narrowband [without] crushing the stars](https://www.sky.test/narrowband_(guide)?utm_source=mail) — *Sky Notes* (Ada Moor), 2026-11-06 · added [[Daily/2026-11-08]] · [[Resources/Wiki/Narrowband|wiki summary]] (checked 2026-11-08)
- [ ] [Four flats are enough](https://sky.test/flats) — *Sky Notes*, 2026-11-01 · added 2026-11-02
### 2026-10

- [ ] [Course: running a home lab](https://school.test/lab) — *School*, n.d. · added [[Daily/2026-10-22]] · a course, not an article
* [ ] Untitled X post — *X* (@ada), n.d. · added [[Daily/2026-10-19]] · https://x.test/ada/status/1

## Done

- [x] [A history of the home server](https://old.test/history) — *Old Times*, 2026-09-01 · added [[Daily/2026-09-02]]
- [x] A talk about backups — *source link not captured*, n.d.

## Notes to self

- [ ] Tidy this list
Some last words without a line end`;

const para = (n: number, about: string) => `<p>${`Paragraph ${n} says something ${about}. `.repeat(12)}</p>`;
export const PAGE = `<!doctype html><html><head><title>Stretch narrowband | Sky Notes</title><meta property="og:title" content="Stretch narrowband without crushing the stars"></head><body>
<nav><a href="/">Home</a> <a href="/all">All</a></nav><div class="cookie-banner">We value your privacy. Accept all cookies.</div>
<article><h1>Stretch narrowband without crushing the stars</h1>
<p>Narrowband data looks <em>empty</em> when it <a href="/x">first arrives</a>.<script>alert(1)</script></p>
<figure><img src="/veil.jpg" alt="Veil"><figcaption>The Veil, before and after</figcaption></figure><img src="data:image/png;base64,xx"><img src="/pixel.gif" width="1">
<p>Credit: Ada Moor/Sky Notes</p><h2>Take the stars out</h2>${para(1, "about stars")}${para(2, "about nebulas")}
<ul><li>Five gentle passes</li><li>Then the stars, at half strength</li></ul><blockquote><p>One heroic pass ruins it.</p></blockquote><pre>stretch  --gentle
  --times 5</pre>${para(3, "about patience")}</article>
<footer>Copyright</footer></body></html>`;
export const JPEG = Buffer.concat([Buffer.from([0xff, 0xd8, 0xff, 0xe0]), Buffer.alloc(5000, 7)]);

/** A web that has only these pages. */
export class FakeWeb implements Web {
  readonly asked: string[] = [];
  readonly pages = new Map<string, string | Error>([["https://www.sky.test/narrowband_(guide)?utm_source=mail", PAGE], ["https://sky.test/flats", `<html><body><article>${para(1, "about flats").repeat(3)}</article></body></html>`]]);
  async page(url: string) {
    this.asked.push(url);
    const page = this.pages.get(url) ?? new Refused("The page answered 403.");
    if (page instanceof Error) throw page;
    return { url, html: page };
  }
  async picture(url: string) {
    this.asked.push(url);
    if (!url.endsWith("veil.jpg")) throw new Refused("no");
    return { type: "image/jpeg", bytes: JPEG };
  }
}

export class Library {
  readonly dir: string;
  constructor(dir: string, list = LIST) {
    this.dir = dir;
    for (const path of ["Resources/Clippings/Sky", "Resources/Wiki", ".obsidian"]) mkdirSync(join(dir, path), { recursive: true });
    this.write("Resources/Reading List.md", list);
    this.write("Resources/Wiki/Narrowband.md", `---\ntitle: Narrowband\nsummary: "Why the signal hides in the\n  darkest \\"few percent\\"."\n---\n\nText`);
  }
  write(file: string, text: string): void {
    writeFileSync(join(this.dir, file), text);
  }
  read(file = "Resources/Reading List.md"): string {
    return readFileSync(join(this.dir, file), "utf8");
  }
  marks(): string {
    return this.read("Resources/Reading Highlights.md");
  }
}
