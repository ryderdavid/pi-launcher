// The real service with a scripted model, in a temporary folder. For the walkthrough in README.md.
import { propose, list, outbox, TOKEN, World } from "./world.ts";

const world = await World.create({ port: Number(process.env.PORT ?? 0) });
world.model.always(({ body }) =>
  JSON.stringify(body.messages).includes("The owner has decided")
    ? "Both notes are in the outbox."
    : { text: "One moment.", tools: [propose([list("milk"), outbox("Call the plumber"), outbox("Book the vet")], { why: "You asked for these.", next: "Tell you when they are in" })] });
console.log(`\nURL=${world.service.url}\nTOKEN=${TOKEN}\nData: ${world.sandbox.data}\nCtrl-C stops it and removes the folder.`);
process.once("SIGINT", () => void world.close().then(() => process.exit(0)));
process.once("SIGTERM", () => void world.close().then(() => process.exit(0)));
