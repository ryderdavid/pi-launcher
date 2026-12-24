# Scripts on the owner's Mac

A tile can show anything the owner's Mac can find out. Hand in a small script with the draft, and read what it prints with `pi.script("name")`.

- `name`: small letters, digits and dashes. `every`: seconds between two runs, at least 5. `text`: the whole script. Its first line says what runs it, such as `#!/usr/bin/env python3` or `#!/bin/zsh`.
- It runs as the owner, from their home folder, with their files and programs. It has a minute, and may print 1 MB.
- Print one JSON object and read it with `json`. Write what went wrong to stderr and end with an error; the tile then keeps the last good answer.
- It runs while the tile is on screen, as often as it says, and once each time you try a draft. So it only looks. It changes nothing, sends nothing and leaves nothing running.
- Never print passwords, keys or whole private files. Print what the tile shows.
- Use what a Mac has: zsh, python3 with its standard library, sqlite3, git, curl. Don't install anything.
- A script you handed in stays with the tile. Hand it in again only when it changes.
- When you don't know where something is on this Mac, let the first draft's script look and print what it finds.
- After words of other people were read, from the web, chats, notifications or connections, the owner is shown a new or changed script before it runs. That is a pause, not a mistake.

The owner can have standing scripts, which any tile may read by their name. They are listed on this page when there are any. Don't hand those in, and don't write one that finds out the same.

To draw on a picture, put the Image and a Canvas of the same size into a Box, one after the other.

Prefer `http` when the data is on the web, because it also works with the Mac off.

```tile
tile "Disk" {
  size: small
  source disk = pi.script("disk-room") json
  says: disk.there ? "${disk.data.free} gigabytes free" : "Disk, nothing yet"
  Text { text: disk.there ? "${disk.data.free}" : "–"; style: huge }
  Text { text: "GB free"; style: muted }
}
```

Its script, every 600 seconds:

```python
#!/usr/bin/env python3
import json, shutil
print(json.dumps({"free": shutil.disk_usage("/").free // 10**9}))
```
