// An invented house that speaks Home Assistant's own language, over HTTP and its websocket. Nothing here is real.
import { createServer, type Server } from "node:http";
import type { AddressInfo } from "node:net";
import { type WebSocket, WebSocketServer } from "ws";

export type Thing = { state: string; attributes: Record<string, any>; area?: string; device?: string; category?: string; hidden?: boolean };
export const HOUSE_KEY = "house-key-for-tests-only";
const bulb = (name: string, on: boolean, brightness = 255): Pick<Thing, "state" | "attributes"> => ({ state: on ? "on" : "off", attributes: { friendly_name: name, supported_color_modes: ["brightness"], color_mode: on ? "brightness" : null, brightness: on ? brightness : null } });

export const AREAS = [
  { area_id: "living", name: "Living room", floor_id: "ground" }, { area_id: "kitchen", name: "Kitchen", floor_id: "ground" }, { area_id: "hall", name: "Hall", floor_id: "ground" },
  { area_id: "studio", name: "Studio", floor_id: "up" }, { area_id: "bedroom", name: "Bedroom", floor_id: "up" }, { area_id: "observatory", name: "Observatory", floor_id: null }, { area_id: "attic", name: "Attic", floor_id: "up" },
];
export const FLOORS = [{ floor_id: "ground", name: "Ground floor", level: 0 }, { floor_id: "up", name: "Upstairs", level: 1 }];

export class HouseServer {
  readonly calls: { domain: string; service: string; data: Record<string, any>; targets: string[] }[] = [];
  readonly things = new Map<string, Thing>(Object.entries({
    "light.living_ceiling": { ...bulb("Living room ceiling", true, 102), area: "living" },
    "light.living_corner": { ...bulb("Living room corner", true, 128), area: "living" },
    "light.living_all": { state: "on", attributes: { friendly_name: "Living room lights", entity_id: ["light.living_ceiling", "light.living_corner"] }, area: "living" },
    "light.kitchen_counter": { ...bulb("Kitchen counter", false), device: "kitchen_lamp" },
    "light.studio_lamp": { ...bulb("Studio lamp", true, 158), area: "studio" },
    "light.bedroom": { state: "off", attributes: { friendly_name: "Bedroom", supported_color_modes: ["onoff"] }, area: "bedroom" },
    "light.router_led": { ...bulb("Router LED", true), area: "studio", category: "config" },
    "light.old_bulb": { state: "unavailable", attributes: { friendly_name: "Old bulb", supported_color_modes: ["onoff"] }, area: "attic" },
    "weather.home": { state: "clear-night", attributes: { friendly_name: "Home", temperature: 41, dew_point: 33, humidity: 72, cloud_coverage: 4, wind_speed: 3, wind_speed_unit: "mph" } },
    "switch.dew_heater": { state: "off", attributes: { friendly_name: "Dew heater" }, area: "observatory" },
    "switch.freezer": { state: "on", attributes: { friendly_name: "Freezer", device_class: "outlet" }, area: "kitchen" },
    "fan.studio": { state: "off", attributes: { friendly_name: "Studio fan" }, area: "studio" },
    "lock.front_door": { state: "locked", attributes: { friendly_name: "Front door" }, area: "hall" },
    "cover.garage": { state: "closed", attributes: { friendly_name: "Garage", device_class: "garage" } },
    "cover.bedroom_blind": { state: "open", attributes: { friendly_name: "Bedroom blind", device_class: "blind", current_position: 100 }, area: "bedroom" },
    "climate.downstairs": { state: "heat", attributes: { friendly_name: "Downstairs", current_temperature: 67, temperature: 68, min_temp: 45, max_temp: 95, target_temp_step: 1, hvac_modes: ["heat", "off"], hvac_action: "heating" }, area: "hall" },
    "scene.evening": { state: "2026-12-01T00:00:00+00:00", attributes: { friendly_name: "Evening", entity_id: ["light.living_ceiling", "light.living_corner", "light.studio_lamp"] } },
    "scene.dark_site": { state: "unknown", attributes: { friendly_name: "Dark site", entity_id: ["light.living_ceiling", "light.studio_lamp", "switch.dew_heater"] } },
    "scene.leaving": { state: "unknown", attributes: { friendly_name: "Leaving", entity_id: ["light.living_ceiling", "lock.front_door"] } },
    "sensor.studio_humidity": { state: "71", attributes: { friendly_name: "Humidity", device_class: "humidity", unit_of_measurement: "%", state_class: "measurement" }, area: "studio" },
    "sensor.power": { state: "640", attributes: { friendly_name: "Power use", device_class: "power", unit_of_measurement: "W", state_class: "measurement" } },
    "binary_sensor.back_door": { state: "off", attributes: { friendly_name: "Back door", device_class: "door" }, area: "kitchen" },
    "script.bedtime": { state: "off", attributes: { friendly_name: "Bedtime" } },
    "automation.lights_down": { state: "on", attributes: { friendly_name: "House dark for the telescope", id: "a1" } },
    "automation.night_check": { state: "on", attributes: { friendly_name: "Heating down for the night", id: "a2" } },
    "automation.warm_kitchen": { state: "on", attributes: { friendly_name: "Kitchen light before you’re awake", id: "a3" } },
    "automation.switched_off": { state: "off", attributes: { friendly_name: "Never runs", id: "a4" } },
    "zone.home": { state: "2", attributes: { friendly_name: "Home", latitude: 51.5, longitude: -0.12 } },
    "sun.sun": { state: "above_horizon", attributes: { next_setting: "", next_rising: "" } },
  } satisfies Record<string, Thing>));
  readonly automations: Record<string, any> = {
    "automation.lights_down": { alias: "House dark for the telescope", triggers: [{ trigger: "time", at: "21:15:00" }], conditions: [], actions: [{ action: "light.turn_off", target: { area_id: ["living", "studio"] } }, { action: "switch.turn_on", target: { entity_id: "switch.dew_heater" } }] },
    "automation.night_check": { alias: "Heating down for the night", trigger: [{ platform: "time", at: "22:30:00" }], condition: [], action: [{ service: "climate.set_temperature", target: { entity_id: "climate.downstairs" }, data: { temperature: 62 } }] },
    "automation.warm_kitchen": { alias: "Kitchen light before you’re awake", triggers: [{ trigger: "time", at: "06:30:00" }], conditions: [{ condition: "state", entity_id: "person.owner", state: "home" }], actions: [{ action: "light.turn_on", target: { entity_id: "light.kitchen_counter" }, data: { brightness_pct: 40 } }] },
    "automation.switched_off": { alias: "Never runs", triggers: [{ trigger: "time", at: "20:00:00" }], actions: [{ action: "light.turn_on", target: { area_id: "bedroom" } }] },
  };
  readonly scripts: Record<string, any> = {};
  /** These say yes and then don't move. */
  readonly stubborn = new Set<string>();
  /** How long a thing takes to follow. */
  slowMs = 0;
  mood: "well" | "down" | "refuses" = "well";
  /** Does it, and loses the line before saying so. */
  loseAnswer = false;
  readonly #sockets = new Set<WebSocket>();
  readonly #watching = new Map<WebSocket, { id: number; only: string[] | undefined }>();
  readonly #server: Server;
  constructor() {
    this.#server = createServer((request, response) => {
      const say = (status: number, body: unknown) => response.writeHead(status, { "content-type": "application/json" }).end(JSON.stringify(body));
      if (this.mood === "down") return void request.socket.destroy();
      if (request.headers.authorization !== `Bearer ${HOUSE_KEY}`) return void say(401, { message: "Unauthorized" });
      let text = "";
      request.on("data", (part) => (text += part)).on("end", () => {
        const [, , what, one, two] = (request.url ?? "").split("/");
        if (what === "states" && request.method === "GET") return one ? (this.things.has(one) ? say(200, this.view(one)) : say(404, { message: "Entity not found." })) : say(200, [...this.things.keys()].map((id) => this.view(id)));
        if (what === "services" && request.method === "POST") {
          if (this.mood === "refuses") return say(500, { message: "Internal" });
          const { entity_id, ...data } = JSON.parse(text || "{}");
          this.call(one!, two!, [entity_id].flat(), data);
          if (this.loseAnswer) return void request.socket.destroy();
          return say(200, []);
        }
        if (what === "config") return say(200, { version: "2026.12.2", time_zone: "Europe/London", unit_system: { temperature: "°F" }, components: [] });
        say(404, { message: "Not found" });
      });
    });
    new WebSocketServer({ server: this.#server, path: "/api/websocket" }).on("connection", (socket) => {
      if (this.mood === "down") return socket.terminate();
      this.#sockets.add(socket);
      socket.on("close", () => (this.#sockets.delete(socket), this.#watching.delete(socket))).on("error", () => {});
      const say = (body: unknown) => socket.send(JSON.stringify(body));
      let known = false;
      say({ type: "auth_required", ha_version: "2026.12.2" });
      socket.on("message", (raw) => {
        const said = JSON.parse(String(raw));
        if (!known) {
          known = said.type === "auth" && said.access_token === HOUSE_KEY;
          say(known ? { type: "auth_ok", ha_version: "2026.12.2" } : { type: "auth_invalid", message: "Invalid access token" });
          return void (known || socket.close());
        }
        const ok = (result: unknown = null) => say({ id: said.id, type: "result", success: true, result });
        const no = (code: string, message: string) => say({ id: said.id, type: "result", success: false, error: { code, message } });
        switch (said.type) {
          case "ping": return say({ id: said.id, type: "pong" });
          case "get_states": return ok([...this.things.keys()].map((id) => this.view(id)));
          case "config/area_registry/list": return ok(AREAS);
          case "config/floor_registry/list": return ok(FLOORS);
          case "config/device_registry/list": return ok([{ id: "kitchen_lamp", name: "Lamp", area_id: "kitchen" }]);
          case "config/entity_registry/list_for_display":
            return ok({ entity_categories: { 0: "config", 1: "diagnostic" }, entities: [...this.things].map(([ei, t]) => ({ ei, pl: "demo", ...(t.area ? { ai: t.area } : {}), ...(t.device ? { di: t.device } : {}), ...(t.category ? { ec: 0 } : {}), ...(t.hidden ? { hb: true } : {}) })) });
          case "automation/config": return this.automations[said.entity_id] ? ok({ config: this.automations[said.entity_id] }) : no("not_found", "Entity not found");
          case "script/config": return this.scripts[said.entity_id] ? ok({ config: this.scripts[said.entity_id] }) : no("not_found", "Entity not found");
          case "subscribe_entities": {
            this.#watching.set(socket, { id: said.id, only: said.entity_ids });
            ok();
            return say({ id: said.id, type: "event", event: { a: Object.fromEntries([...this.things].filter(([id]) => !said.entity_ids || said.entity_ids.includes(id)).map(([id, t]) => [id, { s: t.state, a: t.attributes, c: "x", lc: Date.now() / 1000 }])) } });
          }
          case "history/history_during_period": {
            // A made-up day: numbers go gently up and down around what they are now.
            const from = Date.parse(said.start_time) / 1000, now = Date.now() / 1000;
            return ok(Object.fromEntries((said.entity_ids as string[]).filter((id) => this.things.has(id)).map((id) => {
              const { state, attributes } = this.things.get(id)!, middle = Number(attributes.current_temperature ?? state);
              const steps = Array.from({ length: 48 }, (_, i) => ({ lu: from + ((now - from) * i) / 48, wave: middle * (1 + 0.06 * Math.sin(i / 7)) }));
              return [id, steps.map(({ lu, wave }) => (id.startsWith("climate.") ? { s: state, a: { current_temperature: Math.round(wave) }, lu } : { s: Number.isFinite(wave) ? wave.toFixed(1) : state, lu }))];
            })));
          }
          case "call_service": {
            if (this.mood === "refuses") return no("home_assistant_error", "The device didn't accept this.");
            this.call(said.domain, said.service, [said.target?.entity_id ?? said.service_data?.entity_id].flat(), said.service_data ?? {});
            return ok({ context: {}, response: null });
          }
          default: no("unknown_command", "Unknown command.");
        }
      });
    });
  }
  async start(port = 0): Promise<this> {
    await new Promise<void>((done) => this.#server.listen(port, "127.0.0.1", done));
    return this;
  }
  get url(): string {
    return `http://127.0.0.1:${(this.#server.address() as AddressInfo).port}`;
  }
  /** Every open line drops, and no new one is taken. */
  down(): void {
    this.mood = "down";
    for (const socket of this.#sockets) socket.terminate();
  }
  async stop(): Promise<void> {
    for (const socket of this.#sockets) socket.terminate();
    this.#server.closeAllConnections();
    await new Promise((done) => this.#server.close(done));
  }
  state(id: string): string {
    return this.things.get(id)!.state;
  }
  view(id: string) {
    const { state, attributes } = this.things.get(id)!;
    return { entity_id: id, state, attributes, last_changed: new Date().toISOString() };
  }
  /** Something changed in the house by itself, or because it was asked to. */
  set(id: string, state: string, attributes: Record<string, any> = {}): void {
    const thing = this.things.get(id)!;
    thing.state = state;
    thing.attributes = { ...thing.attributes, ...attributes };
    for (const [socket, { id: line, only }] of this.#watching) if (!only || only.includes(id)) socket.send(JSON.stringify({ id: line, type: "event", event: { c: { [id]: { "+": { s: state, a: attributes, lc: Date.now() / 1000 } } } } }));
  }
  call(domain: string, service: string, targets: string[], data: Record<string, any>): void {
    this.calls.push({ domain, service, data, targets });
    const act = () => {
      for (const id of targets.filter((t) => t && this.things.has(t) && !this.stubborn.has(t))) {
        const { state } = this.things.get(id)!;
        if (domain === "scene") {
          for (const one of this.things.get(id)!.attributes.entity_id as string[]) if (!this.stubborn.has(one)) this.set(one, one.startsWith("lock.") ? "locked" : id === "scene.evening" || one.startsWith("switch.") ? "on" : "off", one.startsWith("light.") && id === "scene.evening" ? { brightness: 102 } : {});
        } else if (service === "turn_on") this.set(id, "on", data.brightness_pct ? { brightness: Math.round(data.brightness_pct * 2.55) } : data.brightness ? { brightness: data.brightness } : domain === "light" && this.things.get(id)!.attributes.supported_color_modes?.includes("brightness") ? { brightness: this.things.get(id)!.attributes.brightness ?? 255 } : {});
        else if (service === "turn_off") this.set(id, "off");
        else if (service === "toggle") this.set(id, state === "on" ? "off" : "on");
        else if (service === "lock") this.set(id, "locked");
        else if (service === "unlock") this.set(id, "unlocked");
        else if (service === "open_cover") this.set(id, "open", { current_position: 100 });
        else if (service === "close_cover") this.set(id, "closed", { current_position: 0 });
        else if (service === "set_cover_position") this.set(id, data.position ? "open" : "closed", { current_position: data.position });
        else if (service === "set_temperature") this.set(id, state, { temperature: data.temperature });
        else if (service === "set_hvac_mode") this.set(id, data.hvac_mode);
      }
    };
    this.slowMs ? setTimeout(act, this.slowMs) : act();
  }
}
