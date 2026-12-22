# Design: Reading

## Context

The vault holds `Resources/Reading List.md` and `Resources/Clippings`. The owner and other tools write in both.

### The list's format, as found on 22 December 2026 (the example is invented)

```
---
title: Reading List
updated: 2026-10-25
---
# Reading List
## Queue
##### 2026-11
- [ ] [A title [with brackets]](https://a.example/x) — *Site* (Author), 2026-11-06 · added [[Daily/2026-11-08]] · [[Resources/Wiki/A note|wiki summary]] (extra)
## Done
- [x] [Another title](https://b.example/y) — *Site*, n.d. · added 2026-09-02
## Needs a link
- [ ] Untitled X post — *X* (@name), n.d. · added [[Daily/2026-10-19]] · https://x.example/1
```

- Month headings have no fixed level. Any part after the title can be missing, and a date can be `n.d.`.
- "not an article" marks a course or a repository. Those can be opened, but their words aren't fetched.
- A line without any web address can't be opened, so the app leaves it out.
- A clipped note may name its page as `source:` or `url:` in its first lines. Then its words are used and the page isn't fetched.

## Decisions

### D1. The vault is precious
Tests use an invented vault. Real writes are small: tick one line, or add to one note. Each one reads the file, prepares the new text beside it, checks the file is unchanged, swaps it in one step, and reads it again. If it changed meanwhile, start over, up to six times; then say so and write nothing. Never delete or rename a note. The look-only switch covers the vault too. Only a service started from the owner's own config knows the real vault.

A read item is ticked where it stands. It is not moved to "Done": the requirement is that only its line changes.

### D2. Where highlights go
All of them go to one note, `Resources/Reading Highlights.md`, with a heading for each article that links to it. One new note is easier to find and to leave than one per article. Each mark ends in a block name (`^pi-…`) that the phone made up. Sent twice, it is there once; Undo finds exactly that line; and the owner can link to it. If the owner has edited the line since, Undo leaves it alone.

Words from a page are written so that Obsidian takes them as plain words: no links, tags, scripts or queries.

### D3. Read on the phone, offline
The Mac fetches each unread article once, as soon as it is on the list, and cleans it (Mozilla Readability, in a thread of its own with a time limit). Its pictures are fetched by the Mac too, so no other server sees the phone. The phone keeps the words and pictures of what is unread. What it can't send waits on the phone, with the same block name.

Pages that need a sign-in, or have fewer than 120 words, are offered as the page itself.

### D4. Why this one
Every pick says why in one short line, from facts: its length, tonight's free time, a related note. The phone works it out itself, so it also works offline and costs nothing.
