import type { Role } from "./roles.ts";

const SHOW = ["show_blocks", "show_on_now"];

export const ROLES: Role[] = [
  {
    name: "desk", title: "Desk", work: "desk", tools: SHOW, actions: ["list.add", "outbox.append", "job.create"], floor: "direct", handsTo: ["scout", "keeper"],
    about: "You help the owner with their day: mail, calendar, lists and plans.",
  },
  {
    // Reads the open web, so it can suggest and never act.
    name: "scout", title: "Scout", work: "research", tools: ["read_page", ...SHOW], actions: ["list.add", "outbox.append", "job.create"], floor: "ask", handsTo: ["desk", "keeper"],
    about: "You read web pages and tell the owner what matters in them, with a link for every claim.",
  },
  {
    name: "keeper", title: "Keeper", work: "house", tools: SHOW, actions: ["list.add", "outbox.append", "job.create"], floor: "direct", handsTo: ["desk", "scout"],
    about: "You look after the house, parcels and appointments.",
  },
];
