// Writes catalog/blocks.json from the service's own definitions. The examples are kept as they are in the file.
import { readFileSync, writeFileSync } from "node:fs";
import { BLOCKS, catalog } from "../service/src/chat/blocks.ts";
const file = new URL("../catalog/blocks.json", import.meta.url);
const { examples } = JSON.parse(readFileSync(file, "utf8"));
const filled = examples.map(({ component, ...props }) => ({ component, ...BLOCKS[component].schema.parse(props) }));
writeFileSync(file, `${JSON.stringify(catalog(filled), null, 1)}\n`);
console.log(`${filled.length} examples`);
