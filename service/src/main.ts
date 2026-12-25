// The service, and the few things the owner does at the Mac:
//   main.ts serve      run the service
//   main.ts pair       show a code to scan with the phone   (--url to give another address)
//   main.ts phones     which phones are paired
//   main.ts revoke ID  disconnect a phone
//   main.ts status     is it running, and what is waiting
//   main.ts hands-off [on|off]   look only: nothing real is sent or changed
//   main.ts key NAME   put in a new key, which is never shown
//   main.ts scripts    what feeds tiles from this Mac
//   main.ts version    which version is running
import { spawnSync } from "node:child_process";
import { existsSync, readFileSync, rmSync, writeFileSync } from "node:fs";
import { createInterface } from "node:readline/promises";
import { Writable } from "node:stream";
import qrcode from "qrcode-generator";
import { type Config, defaultConfigFile, handsOffFile, loadConfig, loadKeys, saveKey } from "./config.ts";
import { watcher } from "./dialogs.ts";
import { KEYS, nameOfKey } from "./engine.ts";
import { Service } from "./service.ts";
import { message } from "./util.ts";

async function ask(config: Config, method: string, path: string, body?: unknown): Promise<any> {
  const answer = await fetch(`http://127.0.0.1:${config.port}${path}`, {
    method, headers: { authorization: `Bearer ${config.token}`, ...(body ? { "content-type": "application/json" } : {}) }, ...(body ? { body: JSON.stringify(body) } : {}),
  }).catch(() => {
    throw new Error("The service isn't running.");
  });
  const text = await answer.text();
  if (!answer.ok) throw new Error(JSON.parse(text).message);
  return text ? JSON.parse(text) : null;
}

/** Two rows of squares in each line of text, dark on light, so any camera can read it. */
export function drawQr(text: string): string {
  const qr = qrcode(0, "M");
  qr.addData(text);
  qr.make();
  const size = qr.getModuleCount();
  const dark = (row: number, column: number) => row >= 0 && column >= 0 && row < size && column < size && qr.isDark(row, column);
  const lines: string[] = [];
  for (let row = -2; row < size + 2; row += 2) {
    let line = "";
    for (let column = -2; column < size + 2; column++) line += dark(row, column) ? (dark(row + 1, column) ? "\u2588" : "\u2580") : dark(row + 1, column) ? "\u2584" : " ";
    lines.push(`\x1b[30;107m${line}\x1b[0m`);
  }
  return lines.join("\n");
}

/** Asks for something without showing it. */
async function hidden(question: string): Promise<string> {
  process.stderr.write(question);
  const silent = new Writable({ write: (_chunk, _encoding, done) => done() });
  const line = createInterface({ input: process.stdin, output: silent, terminal: process.stdin.isTTY });
  const answer = await line.question("");
  line.close();
  process.stderr.write("\n");
  return answer;
}

const HELP = `Pi launcher, on this Mac.

  pi-launcher pair              show a code to scan with the phone
  pi-launcher phones            which phones are connected
  pi-launcher revoke ID         disconnect a phone
  pi-launcher status            is it running, and what is waiting for you
  pi-launcher hands-off on|off  on: look only, nothing real is changed. off: Pi may act, by your rules
  pi-launcher key NAME          put in a new key, such as fastmail. It isn't shown while you paste it
  pi-launcher scripts           what feeds your tiles from this Mac, and when each last ran
  pi-launcher scripts add NAME FILE SECONDS "what it tells"
                                a script of your own that any tile may read
  pi-launcher scripts remove NAME
  pi-launcher version           which version is running`;

async function main([command, ...rest]: string[]): Promise<void> {
  const config = loadConfig(defaultConfigFile());
  const date = (at: number) => new Date(at).toLocaleString("en-GB", { dateStyle: "medium", timeStyle: "short" });
  switch (command) {
    case undefined:
      return console.log(HELP);
    case "serve": {
      const service = await new Service({ config, keys: loadKeys(config.keysFile), handsOff: () => existsSync(handsOffFile()), dialogs: watcher() }).start();
      for (const signal of ["SIGINT", "SIGTERM"] as const) process.once(signal, () => void service.stop().then(() => process.exit(0)));
      return;
    }
    case "pair": {
      const at = rest.indexOf("--url");
      const { link, url } = await ask(config, "POST", "/v1/pair/code", at >= 0 ? { url: rest[at + 1] } : {});
      if (rest.includes("--link")) return console.log(link);
      console.log(`${drawQr(link)}\n\nScan this with Pi on the phone, or with its camera. It works once, for five minutes.\nThe phone will connect to ${url}`);
      return;
    }
    case "phones": {
      const phones = await ask(config, "GET", "/v1/phones");
      console.log(phones.length ? phones.map((p: any) => `${p.id}  ${p.name}  paired ${date(p.pairedAt)}, last seen ${date(p.seenAt)}`).join("\n") : "No phone is paired. Run: pi-launcher pair");
      return;
    }
    case "revoke":
      await ask(config, "DELETE", `/v1/phones/${encodeURIComponent(rest[0] ?? "")}`);
      return console.log("Disconnected. That phone can no longer reach the service.");
    case "status": {
      const status = await ask(config, "GET", "/v1/status");
      return console.log(`Running. ${status.waiting} waiting for you, ${status.unknown} to check. Spent today: $${status.spentToday.toFixed(2)} of $${status.dailyCap}.`);
    }
    case "hands-off": {
      const file = handsOffFile();
      if (rest[0] === "off") rmSync(file, { force: true });
      else if (rest[0] === "on") writeFileSync(file, "", { mode: 0o600 });
      return console.log(existsSync(file) ? "Look only. Nothing outside this Mac is changed." : "Ready. Pi can change things, by the rules you set.");
    }
    case "key": {
      const name = rest[0] ?? "";
      if (!KEYS.includes(name)) throw new Error(`Which key? One of: ${KEYS.join(", ")}.`);
      if (!config.keysFile) throw new Error("There is no file for keys in config.json.");
      saveKey(config.keysFile, name, await hidden(`Paste the new key for ${nameOfKey(name)}, then press Return (it isn't shown): `));
      const restarted = spawnSync("launchctl", ["kickstart", "-k", `gui/${process.getuid!()}/com.ryderdavid.pi-launcher`], { stdio: "ignore" }).status === 0;
      return console.log(restarted ? "Saved, and Pi is starting again with it." : "Saved. Pi uses it the next time it starts.");
    }
    case "scripts": {
      const [what, name = "", file = "", seconds = "", ...about] = rest;
      if (what === "add") {
        await ask(config, "PUT", `/v1/scripts/${encodeURIComponent(name)}`, { text: readFileSync(file, "utf8"), every: Number(seconds), about: about.join(" ") });
        return console.log(`${name} is there for every tile now.`);
      }
      if (what === "remove") {
        await ask(config, "DELETE", `/v1/scripts/${encodeURIComponent(name)}`);
        return console.log(`${name} is gone.`);
      }
      const scripts = await ask(config, "GET", "/v1/scripts");
      const last = (s: any) => (s.at ? `last worked ${date(s.at)}` : "hasn't worked yet") + (s.problem ? `, and then: ${s.problem}` : "");
      return console.log(scripts.length ? scripts.map((s: any) => `${s.id}  every ${s.every >= 120 ? `${Math.round(s.every / 60)} minutes` : `${s.every} seconds`} while a tile shows it, ${last(s)}\n  ${s.file}`).join("\n") : "No tile reads a script yet.");
    }
    case "version":
      return console.log((await ask(config, "GET", "/v1/status")).version);
    default:
      throw new Error(`I don't know "${command}". Try: pair, phones, revoke, status, hands-off, key, scripts, version.`);
  }
}

if (import.meta.main)
  main(process.argv.slice(2)).catch((error) => {
    console.error(message(error));
    process.exit(1);
  });
