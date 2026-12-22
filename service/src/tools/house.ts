// Looking at the house. Nothing here changes anything.
import { z } from "zod";
import { type House, isGroup, sayState, type Thing } from "../sources/house.ts";
import { type Tool, tool } from "./types.ts";

const MOST = 250;
export function houseTools(house: House): Tool[] {
  return [
    tool({
      name: "look_at_house", description: "See the owner's house as it is now: every room with its lights, switches, locks, doors, blinds, heating and sensors, and the scenes. Each line gives the id house.do needs.",
      schema: z.strictObject({ room: z.string().max(80).optional().describe("Only this room"), find: z.string().max(80).optional().describe("Only things with this in their name") }),
      label: () => "Look at the house", subject: () => "house", private: true,
      async run({ room, find }) {
        const { rooms, things } = await house.look();
        const has = (text: string, part: string | undefined) => !part || text.toLowerCase().includes(part.toLowerCase());
        const shown = things.filter((t) => !(t.kind === "light" && isGroup(t.state.attributes) && !find) && has(rooms.find((r) => r.id === t.room)?.name ?? "", room) && (has(t.name, find) || has(t.id, find)));
        const line = (t: Thing) => `- ${t.name} [${t.id}]: ${sayState(t)}`;
        const parts = [...rooms.map((r) => [r.name + (r.floor ? ` (${r.floor})` : ""), shown.filter((t) => t.room === r.id && t.kind !== "scene")] as const), ["No room", shown.filter((t) => !t.room && t.kind !== "scene")] as const, ["Scenes", shown.filter((t) => t.kind === "scene")] as const].filter(([, list]) => list.length);
        if (!parts.length) return "Nothing in the house matches that.";
        const text = parts.map(([name, list]) => `${name}\n${list.map(line).join("\n")}`).join("\n\n").split("\n");
        return { found: [{ title: "Your house", detail: "Home Assistant, just now", text: text.slice(0, MOST).join("\n") + (text.length > MOST ? `\n${text.length - MOST} more lines. Ask for one room, or find by name.` : "") }] };
      },
    }),
  ];
}
