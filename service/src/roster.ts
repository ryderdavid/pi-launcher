import type { Role } from "./roles.ts";

export const ROLES: Role[] = [
  {
    name: "desk", title: "Desk", work: "desk", tools: ["show_on_now"], actions: ["list.add", "outbox.append"], floor: "direct",
    about: "You help the owner with their day: mail, calendar, lists and plans.",
  },
  {
    // Reads the open web, so it can suggest and never act.
    name: "scout", title: "Scout", work: "research", tools: ["read_page", "show_on_now"], actions: ["list.add", "outbox.append"], floor: "ask",
    about: "You read web pages and tell the owner what matters in them, with a link for every claim.",
  },
];
