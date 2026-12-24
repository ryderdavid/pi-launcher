// Append only. Each entry moves the database one version up; never change one that has shipped.
export const MIGRATIONS: string[] = [
  `
CREATE TABLE jobs (
  id TEXT PRIMARY KEY, title TEXT NOT NULL, role TEXT NOT NULL, work TEXT NOT NULL, prompt TEXT NOT NULL,
  schedule TEXT NOT NULL, repeatable INTEGER NOT NULL DEFAULT 0, minutes REAL, turns INTEGER,
  enabled INTEGER NOT NULL DEFAULT 1, next_due INTEGER, created_at INTEGER NOT NULL, deleted_at INTEGER
) STRICT;
CREATE INDEX jobs_due ON jobs(enabled, next_due);

CREATE TABLE conversations (
  id TEXT PRIMARY KEY, role TEXT NOT NULL, title TEXT, session_file TEXT, created_at INTEGER NOT NULL
) STRICT;

CREATE TABLE runs (
  id TEXT PRIMARY KEY, job_id TEXT REFERENCES jobs(id), conversation_id TEXT NOT NULL REFERENCES conversations(id),
  kind TEXT NOT NULL, lane TEXT NOT NULL, role TEXT NOT NULL, work TEXT NOT NULL, prompt TEXT NOT NULL, floor TEXT NOT NULL,
  status TEXT NOT NULL, reason TEXT, minutes REAL NOT NULL, turn_limit INTEGER NOT NULL,
  queued_at INTEGER NOT NULL, started_at INTEGER, ended_at INTEGER, pid INTEGER, pid_started TEXT,
  route TEXT, host TEXT, cost REAL NOT NULL DEFAULT 0, cost_unknown INTEGER NOT NULL DEFAULT 0,
  turns INTEGER NOT NULL DEFAULT 0, retries INTEGER NOT NULL DEFAULT 0, result TEXT,
  card_id TEXT, continues TEXT, replaces TEXT
) STRICT;
CREATE INDEX runs_status ON runs(status, queued_at);
CREATE UNIQUE INDEX runs_one_followup ON runs(card_id) WHERE kind='followup';
CREATE UNIQUE INDEX runs_one_replacement ON runs(replaces) WHERE replaces IS NOT NULL;

CREATE TABLE cards (
  id TEXT PRIMARY KEY, run_id TEXT NOT NULL UNIQUE REFERENCES runs(id), status TEXT NOT NULL, version INTEGER NOT NULL DEFAULT 1,
  digest TEXT NOT NULL, why TEXT, next TEXT, note TEXT, created_at INTEGER NOT NULL, expires_at INTEGER NOT NULL, decided_at INTEGER
) STRICT;
CREATE INDEX cards_status ON cards(status);

CREATE TABLE items (
  id TEXT PRIMARY KEY, run_id TEXT NOT NULL REFERENCES runs(id), card_id TEXT REFERENCES cards(id), position INTEGER NOT NULL,
  action TEXT NOT NULL, args TEXT NOT NULL, level TEXT NOT NULL, status TEXT NOT NULL, unknown_of TEXT, reason TEXT, result TEXT,
  not_before INTEGER, created_at INTEGER NOT NULL, updated_at INTEGER NOT NULL
) STRICT;
CREATE INDEX items_card ON items(card_id);
CREATE INDEX items_status ON items(status);

CREATE TABLE item_versions (
  item_id TEXT NOT NULL REFERENCES items(id), version INTEGER NOT NULL, args TEXT NOT NULL, level TEXT NOT NULL, digest TEXT NOT NULL,
  at INTEGER NOT NULL, PRIMARY KEY (item_id, version)
) STRICT;

CREATE TABLE proposals (
  run_id TEXT NOT NULL REFERENCES runs(id), call_id TEXT NOT NULL, answer TEXT NOT NULL, PRIMARY KEY (run_id, call_id)
) STRICT;

CREATE TABLE levels (action TEXT PRIMARY KEY, level TEXT NOT NULL) STRICT;

CREATE TABLE spending (
  id INTEGER PRIMARY KEY, run_id TEXT NOT NULL REFERENCES runs(id), day TEXT NOT NULL, route TEXT NOT NULL, cost REAL, at INTEGER NOT NULL
) STRICT;
CREATE INDEX spending_day ON spending(day);

CREATE TABLE requests (key TEXT PRIMARY KEY, answer TEXT NOT NULL, at INTEGER NOT NULL) STRICT;
`,
  `
CREATE TABLE meta (key TEXT PRIMARY KEY, value TEXT NOT NULL) STRICT;

CREATE TABLE phones (
  id TEXT PRIMARY KEY, name TEXT NOT NULL, install TEXT NOT NULL UNIQUE, token_hash TEXT NOT NULL UNIQUE, proof_key TEXT, push_token TEXT,
  created_at INTEGER NOT NULL, seen_at INTEGER NOT NULL, revoked_at INTEGER
) STRICT;
CREATE TABLE pair_codes (hash TEXT PRIMARY KEY, expires_at INTEGER NOT NULL, phone_id TEXT, install TEXT) STRICT;

CREATE TABLE feed (
  subject TEXT PRIMARY KEY, version INTEGER NOT NULL, section TEXT NOT NULL, body TEXT NOT NULL, alert TEXT NOT NULL DEFAULT 'none',
  at INTEGER NOT NULL, gone INTEGER NOT NULL DEFAULT 0
) STRICT;
CREATE INDEX feed_version ON feed(version);
`,
  `
-- What the owner sees as one conversation. It can hold several of Pi's own, one for each role that took part.
CREATE TABLE chats (
  id TEXT PRIMARY KEY, title TEXT NOT NULL, role TEXT NOT NULL, spoken INTEGER NOT NULL DEFAULT 0, last_seq INTEGER NOT NULL DEFAULT 0,
  created_at INTEGER NOT NULL, updated_at INTEGER NOT NULL
) STRICT;
CREATE INDEX chats_recent ON chats(spoken, updated_at);
ALTER TABLE conversations ADD COLUMN chat_id TEXT REFERENCES chats(id);
CREATE INDEX conversations_chat ON conversations(chat_id);
ALTER TABLE runs ADD COLUMN said TEXT;
ALTER TABLE runs ADD COLUMN from_run TEXT;
CREATE TABLE events (
  chat_id TEXT NOT NULL REFERENCES chats(id), seq INTEGER NOT NULL, run_id TEXT NOT NULL, type TEXT NOT NULL, key TEXT, body TEXT NOT NULL,
  PRIMARY KEY (chat_id, seq)
) STRICT, WITHOUT ROWID;
CREATE INDEX events_run ON events(run_id, type);
`,
  `
-- What the service found out itself about something proposed, such as who is in a conversation.
ALTER TABLE items ADD COLUMN facts TEXT;
-- Conversations in which mail, notes or the calendar were read, and the web addresses that came up in them.
ALTER TABLE chats ADD COLUMN private INTEGER NOT NULL DEFAULT 0;
CREATE TABLE links (chat_id TEXT NOT NULL REFERENCES chats(id), url TEXT NOT NULL, PRIMARY KEY (chat_id, url)) STRICT, WITHOUT ROWID;
`,
  `
-- What was read for an answer, by number within its conversation, and what the owner doesn't count.
CREATE TABLE sources (
  chat_id TEXT NOT NULL REFERENCES chats(id), n INTEGER NOT NULL, run_id TEXT NOT NULL, tool TEXT NOT NULL, what TEXT NOT NULL,
  title TEXT NOT NULL, detail TEXT, url TEXT, text TEXT, at INTEGER NOT NULL, PRIMARY KEY (chat_id, n)
) STRICT;
ALTER TABLE conversations ADD COLUMN without TEXT;
-- Once a page was open beside a conversation, everything proposed in it asks.
ALTER TABLE chats ADD COLUMN floor TEXT;
-- The pages whose text a Pi conversation already has.
CREATE TABLE heard (conversation_id TEXT NOT NULL REFERENCES conversations(id), n INTEGER NOT NULL, PRIMARY KEY (conversation_id, n)) STRICT, WITHOUT ROWID;
`,
  `
-- The words of the articles on the reading list, and what the owner kept from them.
CREATE TABLE articles (
  id TEXT PRIMARY KEY, url TEXT NOT NULL, state TEXT NOT NULL, title TEXT, blocks TEXT, words INTEGER NOT NULL DEFAULT 0, why TEXT,
  tries INTEGER NOT NULL DEFAULT 0, next_at INTEGER NOT NULL DEFAULT 0, seen_at INTEGER NOT NULL
) STRICT;
CREATE TABLE marks (
  id TEXT PRIMARY KEY, item TEXT NOT NULL, title TEXT NOT NULL, kind TEXT NOT NULL, text TEXT NOT NULL, block INTEGER, at INTEGER NOT NULL
) STRICT;
CREATE INDEX marks_item ON marks(item, at);
`,
  `
-- Tools of connected servers: as they are now, and the shape the owner allowed. NULL: not looked at. Empty: turned off.
CREATE TABLE connected_tools (
  server TEXT NOT NULL, tool TEXT NOT NULL, title TEXT NOT NULL, about TEXT NOT NULL, inputs TEXT NOT NULL, reads INTEGER NOT NULL, shape TEXT NOT NULL,
  ticked TEXT, gone INTEGER NOT NULL DEFAULT 0, seen_at INTEGER NOT NULL, PRIMARY KEY (server, tool)
) STRICT, WITHOUT ROWID;
`,
  `
-- Answers kept on the home screen: the job that works them out again, and the run whose answer is shown.
CREATE TABLE widgets (id TEXT PRIMARY KEY, job_id TEXT NOT NULL REFERENCES jobs(id), run_id TEXT, at INTEGER, seen_at INTEGER NOT NULL, created_at INTEGER NOT NULL) STRICT;
CREATE UNIQUE INDEX widgets_job ON widgets(job_id);
`,
  `
-- What a job may do with nobody there, whether it keeps quiet hours, from when on mail counts for it, and the only tools it may use.
ALTER TABLE jobs ADD COLUMN alone TEXT NOT NULL DEFAULT 'ask';
ALTER TABLE jobs ADD COLUMN quiet INTEGER NOT NULL DEFAULT 0;
ALTER TABLE jobs ADD COLUMN since INTEGER NOT NULL DEFAULT 0;
ALTER TABLE jobs ADD COLUMN uses TEXT;
-- The job that the owner's words are about.
ALTER TABLE runs ADD COLUMN about_job TEXT;
-- What has started a job already, so nothing starts it twice.
CREATE TABLE job_events (job_id TEXT NOT NULL REFERENCES jobs(id), key TEXT NOT NULL, at INTEGER NOT NULL, PRIMARY KEY (job_id, key)) STRICT, WITHOUT ROWID;
-- Every change the owner makes to what Pi does, with the rows as they were and as they became, for undo.
CREATE TABLE changes (id TEXT PRIMARY KEY, at INTEGER NOT NULL, title TEXT NOT NULL, lines TEXT NOT NULL, rows TEXT NOT NULL, undone_at INTEGER) STRICT;
-- What the owner gave a role or took from it. '*' is every role.
CREATE TABLE access (role TEXT NOT NULL, name TEXT NOT NULL, allowed INTEGER NOT NULL, PRIMARY KEY (role, name)) STRICT, WITHOUT ROWID;
-- Skills: words that Pi follows. One from a file counts only in the shape the owner has opened.
CREATE TABLE skills (
  id TEXT PRIMARY KEY, title TEXT NOT NULL, about TEXT NOT NULL, text TEXT NOT NULL, role TEXT, made_by TEXT NOT NULL, file TEXT, shape TEXT NOT NULL, opened TEXT,
  enabled INTEGER NOT NULL DEFAULT 0, job_id TEXT REFERENCES jobs(id), used INTEGER NOT NULL DEFAULT 0, used_at INTEGER, created_at INTEGER NOT NULL, deleted_at INTEGER
) STRICT;
-- New abilities: the owner's words, what Pi made of them, what they unticked, and what was made when they kept it.
CREATE TABLE abilities (
  id TEXT PRIMARY KEY, request TEXT NOT NULL, status TEXT NOT NULL, draft TEXT, off TEXT NOT NULL DEFAULT '[]', run_id TEXT, trial_id TEXT, tried_at INTEGER,
  job_id TEXT, skill_id TEXT, widget_id TEXT, created_at INTEGER NOT NULL, updated_at INTEGER NOT NULL
) STRICT;
-- What a trial would have done. Nothing carries these out.
CREATE TABLE trials (run_id TEXT NOT NULL REFERENCES runs(id), position INTEGER NOT NULL, action TEXT NOT NULL, level TEXT NOT NULL, shown TEXT NOT NULL, PRIMARY KEY (run_id, position)) STRICT, WITHOUT ROWID;
-- How each connection and model did last.
CREATE TABLE health (name TEXT PRIMARY KEY, ok_at INTEGER, bad_at INTEGER, why TEXT, expired INTEGER NOT NULL DEFAULT 0) STRICT, WITHOUT ROWID;
`,
  `
-- Programs that feed tiles, under their name, with what each last printed. "every" is in seconds.
-- "about" is what a standing script of the owner's tells. Others belong to tiles and have none.
CREATE TABLE scripts (id TEXT PRIMARY KEY, about TEXT, every INTEGER NOT NULL, text TEXT NOT NULL, said TEXT, at INTEGER, problem TEXT, tried_at INTEGER, created_at INTEGER NOT NULL) STRICT;
-- Drafts of tiles, and what the phone said when it tried each. "making" is the piece of work a draft belongs to; only its latest counts.
CREATE TABLE drafts (
  id TEXT PRIMARY KEY, making TEXT NOT NULL, n INTEGER NOT NULL, phone TEXT, size TEXT NOT NULL, text TEXT NOT NULL, scripts TEXT NOT NULL, asked_at INTEGER NOT NULL,
  checked_at INTEGER, result TEXT, picture BLOB, line TEXT NOT NULL DEFAULT '', inputs TEXT NOT NULL DEFAULT '[]', servers TEXT NOT NULL DEFAULT '[]', UNIQUE (making, n)
) STRICT;
-- Tiles being made or changed. "allowed" are the scripts that may run and, as "server:name", who may get text from chats and notifications, "pending" a draft that waits for the owner's yes, "shown" the draft whose picture the run starts with.
CREATE TABLE makings (
  id TEXT PRIMARY KEY, phone TEXT, words TEXT NOT NULL, size TEXT NOT NULL, tile_id TEXT, status TEXT NOT NULL, run_id TEXT, tries INTEGER NOT NULL, web INTEGER NOT NULL, allowed TEXT NOT NULL,
  pending TEXT, said TEXT, shown TEXT, created_at INTEGER NOT NULL, updated_at INTEGER NOT NULL
) STRICT;
CREATE INDEX makings_run ON makings(run_id);
-- The owner's tiles and every version they kept, with their words and Pi's line about it.
CREATE TABLE tiles (id TEXT PRIMARY KEY, name TEXT NOT NULL, size TEXT NOT NULL, version INTEGER NOT NULL, created_at INTEGER NOT NULL, removed_at INTEGER) STRICT;
CREATE TABLE tile_versions (
  tile_id TEXT NOT NULL, n INTEGER NOT NULL, name TEXT NOT NULL, size TEXT NOT NULL, text TEXT NOT NULL, scripts TEXT NOT NULL, words TEXT NOT NULL, line TEXT, web INTEGER NOT NULL, servers TEXT NOT NULL DEFAULT '[]', at INTEGER NOT NULL, PRIMARY KEY (tile_id, n)
) STRICT, WITHOUT ROWID;
`,
  `
-- MCP servers and APIs the owner added. "key" names an entry in the keys file, never the key itself. A removed one stays a while, for undo.
CREATE TABLE connections (
  name TEXT PRIMARY KEY, kind TEXT NOT NULL, url TEXT NOT NULL, about TEXT NOT NULL, key TEXT, place TEXT NOT NULL, probe TEXT, post_reads INTEGER NOT NULL DEFAULT 0, created_at INTEGER NOT NULL, removed_at INTEGER
) STRICT;
-- "silent": its server doesn't say whether it changes anything. "said": the shape for which the owner said that it only looks things up.
ALTER TABLE connected_tools ADD COLUMN silent INTEGER NOT NULL DEFAULT 0;
ALTER TABLE connected_tools ADD COLUMN said TEXT;
`,
];
