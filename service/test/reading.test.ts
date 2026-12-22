import assert from "node:assert/strict";
import { chmodSync, existsSync, lstatSync, readdirSync, renameSync, statSync, symlinkSync, utimesSync } from "node:fs";
import { join } from "node:path";
import { afterEach, beforeEach, describe, test } from "node:test";
import { cleanPage, fromMarkdown } from "../src/clean.ts";
import { addMark, dropMark, inert, parseList, savedId } from "../src/sources/vault.ts";
import { FakeWeb, JPEG, Library, LIST, PAGE } from "./library.ts";
import { TOKEN, until, World } from "./world.ts";

const STARS = savedId("https://sky.test/narrowband_(guide)");
const FLATS = savedId("https://sky.test/flats");
const VAULT = { list: "Resources/Reading List.md", clippings: "Resources/Clippings", marks: "Resources/Reading Highlights.md" };

describe("reading", () => {
  let world: World;
  let library: Library;
  let web: FakeWeb;
  let off = false;
  beforeEach(async () => {
    off = false;
    web = new FakeWeb();
    world = await World.create();
    library = new Library(join(world.sandbox.data, "..", "vault"));
    await world.restart({ vault: { dir: library.dir, ...VAULT } }, { web, handsOff: () => off });
  });
  afterEach(() => world.close());
  const view = () => world.call("GET", "/v1/reading");
  const item = async (id: string) => (await view()).items.find((i: any) => i.id === id);
  const settled = (id = STARS) => until(async () => { const i = await item(id); return i?.state !== "waiting" && i; }, "the article");
  const keep = (mark: string, text: string, kind = "keep", id = STARS) => world.raw("PUT", `/v1/reading/${id}/marks/${mark}`, { kind, text, block: 2 });

  test("the owner's list is read as they write it", async () => {
    const list = parseList(LIST);
    assert.deepEqual(list.map((i) => [i.title, i.site, i.author, i.added, i.done, i.note, i.article]), [
      ["Stretch narrowband [without] crushing the stars", "Sky Notes", "Ada Moor", "2026-11-08", false, "Resources/Wiki/Narrowband", true],
      ["Four flats are enough", "Sky Notes", null, "2026-11-02", false, null, true],
      ["Course: running a home lab", "School", null, "2026-10-22", false, null, false],
      ["Saved from X, @ada", "X", "@ada", "2026-10-19", false, null, true],
      ["A history of the home server", "Old Times", null, "2026-09-02", true, null, true],
    ]);
    assert.equal(list[0]!.url, "https://www.sky.test/narrowband_(guide)?utm_source=mail");
    assert.equal(list[0]!.id, STARS, "the same page is the same item, however it was linked");
  });

  test("Mark as read", async () => {
    const file = join(library.dir, VAULT.list);
    chmodSync(file, 0o640);
    assert.deepEqual(await world.call("PUT", `/v1/reading/${STARS}/read`, { read: true }), { id: STARS, done: true });
    const [before, after] = [LIST.split("\n"), library.read().split("\n")];
    assert.equal(before.length, after.length);
    const changed = before.flatMap((line, i) => (line === after[i] ? [] : [[line, after[i]]]));
    assert.equal(changed.length, 1);
    assert.equal(changed[0]![1], changed[0]![0]!.replace("- [ ]", "- [x]"));
    assert.equal((await item(STARS)).done, true);
    assert.equal(statSync(file).mode & 0o777, 0o640);
    assert.deepEqual(readdirSync(join(library.dir, "Resources")).filter((name) => name.includes("tmp")), [], "nothing is left beside it");
    // Again changes nothing, and Undo gives back exactly the note that was there.
    await world.call("PUT", `/v1/reading/${STARS}/read`, { read: true });
    await world.call("PUT", `/v1/reading/${STARS}/read`, { read: false });
    assert.equal(library.read(), LIST);
    assert.deepEqual(await world.raw("PUT", "/v1/reading/read_nothing/read", { read: true }).then((a) => [a.status, a.body.code]), [404, "not_on_list"]);
  });

  test("Edited meanwhile", async () => {
    // The owner types while the service is about to replace the note: twice in a row, in two notes.
    let typed = 0;
    world.service.reading.vault!.meanwhile = (file) => {
      if (typed++ < 2) library.write(file.slice(library.dir.length + 1), `${library.read(file.slice(library.dir.length + 1))}\nTyped by hand ${typed}`);
    };
    await world.call("PUT", `/v1/reading/${FLATS}/read`, { read: true });
    assert.equal(library.read(), `${LIST.replace("- [ ] [Four", "- [x] [Four")}\nTyped by hand 1\nTyped by hand 2`);
    typed = 0;
    assert.equal((await keep("aaaaaaaa1", "The signal hides in the darkest percent.")).status, 200);
    const marks = library.marks();
    for (const part of ["Typed by hand 1", "Typed by hand 2", "> The signal hides in the darkest percent. ^pi-aaaaaaaa1"]) assert.ok(marks.includes(part), part);
    // Other writers wait for each other, so none is lost.
    await Promise.all([1, 2, 3, 4, 5].map((n) => keep(`bbbbbbbb${n}`, `Number ${n}`)));
    for (const n of [1, 2, 3, 4, 5]) assert.ok(library.marks().includes(`> Number ${n} ^pi-bbbbbbbb${n}`));
    // When it never stops changing, nothing is written and the owner is told.
    world.service.reading.vault!.meanwhile = (file) => library.write(file.slice(library.dir.length + 1), `${library.read(file.slice(library.dir.length + 1))}.`);
    const busy = await world.raw("PUT", `/v1/reading/${STARS}/read`, { read: true });
    assert.deepEqual([busy.status, busy.body.code], [409, "vault_busy"]);
    assert.ok(library.read().includes("- [ ] [Stretch"));
  });

  test("Written offline", async () => {
    // The phone sends what it kept, loses the answer, and sends it again. Even if the Mac stopped in between.
    await keep("cccccccc1", "Take the stars out before you stretch.");
    await world.restart();
    world.service.core.db.run("DELETE FROM marks");
    assert.equal((await keep("cccccccc1", "Take the stars out before you stretch.")).status, 200);
    await keep("cccccccc1", "Take the stars out before you stretch.");
    await keep("cccccccc2", "Try this on the Veil", "note");
    assert.equal(library.marks(), `# Reading Highlights

## [Stretch narrowband \\[without\\] crushing the stars](https://www.sky.test/narrowband_%28guide%29?utm_source=mail)

> Take the stars out before you stretch. ^pi-cccccccc1

Try this on the Veil ^pi-cccccccc2
`);
    await keep("dddddddd1", "Four is enough", "keep", FLATS);
    await keep("cccccccc3", "Bring them back last.");
    assert.match(library.marks(), /cccccccc2\n\n> Bring them back last\. \^pi-cccccccc3\n\n## \[Four flats are enough\]\(https:\/\/sky\.test\/flats\)\n\n> Four is enough \^pi-dddddddd1\n$/);
    assert.deepEqual((await view()).marks[STARS].map((m: any) => [m.kind, m.text, m.block]), [["keep", "Take the stars out before you stretch.", 2], ["note", "Try this on the Veil", 2], ["keep", "Bring them back last.", 2]]);
    // Undo takes out that one thing. What the owner has worked on since stays.
    await world.call("DELETE", `/v1/reading/${STARS}/marks/cccccccc2`);
    await world.call("DELETE", `/v1/reading/${STARS}/marks/cccccccc2`);
    assert.ok(!library.marks().includes("Try this"));
    library.write(VAULT.marks, library.marks().replace("Bring them back last.", "Bring them back last, at half strength."));
    const changed = await world.raw("DELETE", `/v1/reading/${STARS}/marks/cccccccc3`);
    assert.deepEqual([changed.status, changed.body.code], [409, "note_changed"]);
    assert.ok(library.marks().includes("at half strength"));
  });

  test("words from a page can't do anything in Obsidian", () => {
    const nasty = "- [ ] do it [[Secret]] <% tp.system %> `$= dv.pages()` ![](https://evil.test/x.png) #tag %%hidden%% {{x}} $x$ ^pi-other\n## New heading";
    const safe = inert(nasty);
    assert.ok(!/(^|[^\\])[[\]`#$%^{}]/.test(safe), safe);
    assert.ok(!safe.includes("<") && !safe.includes("\n") && safe.startsWith("\\- "));
    const note = addMark("", "Bad ](https://evil.test) title", "https://a.test/x) [y](https://evil.test", { id: "eeeeeeee1", kind: "keep", text: nasty });
    assert.equal(note.split("\n").filter((l) => l.startsWith("#")).length, 1);
    assert.ok(note.includes("](https://a.test/x%29%20[y]%28https://evil.test)"));
    assert.equal(dropMark(note, { id: "eeeeeeee1", kind: "keep", text: nasty })?.includes("eeeeeeee1"), false);
  });

  test("Page can't be cleaned", async () => {
    web.pages.set("https://sky.test/flats", "<html><body><div>Please enable JavaScript to continue.</div></body></html>");
    world.service.core.db.run("DELETE FROM articles");
    await world.restart();
    assert.deepEqual(await settled(FLATS).then((i) => [i.state, i.minutes, i.why]), ["none", null, "This page has no text that can be shown here. You can read the page itself."]);
    assert.deepEqual(await world.raw("GET", `/v1/reading/${FLATS}`).then((a) => [a.status, a.body.code]), [409, "no_text"]);
    const list = (await until(async () => { const v = await view(); return v.items.every((i: any) => i.done || i.state !== "waiting") && v; })).items;
    assert.deepEqual(list.map((i: any) => i.state), ["ready", "none", "none", "none", "waiting"], "a course isn't fetched, and neither is what was read already");
    assert.ok(!web.asked.some((url) => url.includes("school.test") || url.includes("old.test")));
    // The owner clips it in Obsidian. Then its words are here after all.
    library.write("Resources/Clippings/Sky/Flats.md", `---\nsource: "https://www.sky.test/flats?utm_medium=x"\n---\n\n${"Flats take out the dust. ".repeat(60)}\n\n## How many\n\nFour.`);
    world.pass(3_700_000);
    const now = await until(async () => { const i = await item(FLATS); return i.state === "ready" && i; });
    assert.equal(now.minutes, 1);
    assert.deepEqual((await world.call("GET", `/v1/reading/${FLATS}`)).blocks.slice(1), [{ k: "h", t: "How many" }, { k: "p", t: "Four." }]);
  });

  test("an article arrives as plain words, with its pictures", async () => {
    const saved = await settled();
    await settled(FLATS);
    assert.deepEqual([saved.state, saved.minutes, saved.picture, saved.note], ["ready", 1, true, { name: "Narrowband", summary: 'Why the signal hides in the darkest "few percent".' }]);
    const { blocks, url } = await world.call("GET", `/v1/reading/${STARS}`);
    assert.equal(url, "https://www.sky.test/narrowband_(guide)?utm_source=mail");
    assert.deepEqual(blocks.filter((b: any) => !/^Paragraph/.test(b.t)), [
      { k: "p", t: "Narrowband data looks empty when it first arrives." }, { k: "img", n: 0, t: "The Veil, before and after" }, { k: "h", t: "Take the stars out" },
      { k: "li", t: "• Five gentle passes" }, { k: "li", t: "• Then the stars, at half strength" }, { k: "q", t: "One heroic pass ruins it." }, { k: "code", t: "stretch  --gentle\n  --times 5" },
    ]);
    const picture = await fetch(`${world.service.url}/v1/reading/${STARS}/pictures/0`, { headers: { authorization: `Bearer ${TOKEN}` } });
    assert.deepEqual([picture.headers.get("content-type"), picture.headers.get("x-content-type-options"), Buffer.from(await picture.arrayBuffer()).equals(JPEG)], ["image/jpeg", "nosniff", true]);
    assert.equal((await fetch(`${world.service.url}/v1/reading/${STARS}/pictures/0`)).status, 401);
    // Fetched once, not at every look or start.
    await until(async () => (await view()).items.every((i: any) => i.done || i.state !== "waiting"));
    const asked = web.asked.length;
    await world.restart();
    world.pass(3_700_000);
    await view();
    assert.equal(web.asked.length, asked);
  });

  test("a page that doesn't answer is tried again later", async () => {
    web.pages.set("https://sky.test/flats", new Error("timeout"));
    world.service.core.db.run("DELETE FROM articles");
    await world.restart();
    await until(() => world.service.core.db.get("SELECT 1 FROM articles WHERE id=? AND tries=1", FLATS));
    assert.equal((await item(FLATS)).state, "waiting");
    web.pages.set("https://sky.test/flats", PAGE);
    world.pass(11 * 60_000);
    assert.equal((await settled(FLATS)).state, "ready");
  });

  test("a slow page is given up", async () => {
    await assert.rejects(cleanPage(PAGE, "https://sky.test/", 1), /too long/);
  });

  test("a clipped note reads like its page", () => {
    assert.deepEqual(fromMarkdown("---\na: 1\n---\n# Title\nOne [link](https://a.test/x) and **bold** _soft_ `code`\nsame line [[Note|shown]]\n\n- [ ] first\n2. second\n\n> [!note] Said\n> more\n\n![A cat](https://a.test/cat.png)\n\n| a | b |\n|---|---|\n| 1 | 2 |\n\n```js\nx = 1\n```\n***\nEnd \\* here").blocks, [
      { k: "h", t: "Title" }, { k: "p", t: "One link and bold soft code same line shown" }, { k: "li", t: "• first" }, { k: "li", t: "2. second" }, { k: "q", t: "Said more" },
      { k: "img", url: "https://a.test/cat.png", t: "A cat" }, { k: "p", t: "a · b" }, { k: "p", t: "1 · 2" }, { k: "code", t: "x = 1" }, { k: "p", t: "End * here" },
    ]);
  });

  test("look only means the vault too", async () => {
    off = true;
    for (const answer of [await world.raw("PUT", `/v1/reading/${STARS}/read`, { read: true }), await keep("ffffffff1", "Words")]) assert.deepEqual([answer.status, answer.body.code], [409, "hands_off"]);
    assert.equal(library.read(), LIST);
    assert.ok(!existsSync(join(library.dir, VAULT.marks)));
  });

  test("a linked note stays a link, and a vault that is away says so", async () => {
    const file = join(library.dir, VAULT.list);
    renameSync(file, join(library.dir, "Real.md"));
    symlinkSync("../Real.md", file);
    utimesSync(join(library.dir, "Real.md"), 1, 1);
    await world.call("PUT", `/v1/reading/${STARS}/read`, { read: true });
    assert.ok(lstatSync(file).isSymbolicLink());
    assert.ok(library.read("Real.md").includes("- [x] [Stretch"));
    renameSync(library.dir, `${library.dir}-away`);
    assert.deepEqual(await world.raw("PUT", `/v1/reading/${STARS}/read`, { read: false }).then((a) => [a.status, a.body.code]), [409, "vault_away"]);
    assert.deepEqual(await view().then((v) => [v.connected, v.items]), [false, []]);
    assert.ok(!existsSync(library.dir), "no vault is made up in its place");
    renameSync(`${library.dir}-away`, library.dir);
  });
});
