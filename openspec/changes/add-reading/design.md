# Design: Reading

## Context

The vault holds `Resources/Reading List.md` and `Resources/Clippings`. Their format has not been read yet; the first task does that and records it.

## Decisions

### D1. The vault is precious
Tests use a copy made for them. Real writes are small: tick one line, or add to one note. Each one reads the file, checks it is unchanged, writes, and reads it again. If it changed meanwhile, start over. Never delete or rename.

### D2. Read on the phone, offline
Tonight's articles are fetched overnight and kept on the phone as clean text and pictures.

### D3. Why this one
Every pick says why in one short line, from facts: its length, tonight's free time, a related note.
