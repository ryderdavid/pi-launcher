import { defaultConfigFile, loadConfig, loadKeys } from "./config.ts";
import { Service } from "./service.ts";
import { message } from "./util.ts";

try {
  const config = loadConfig(defaultConfigFile());
  const service = await new Service({ config, keys: loadKeys(config.keysFile) }).start();
  for (const signal of ["SIGINT", "SIGTERM"] as const) process.once(signal, () => void service.stop().then(() => process.exit(0)));
} catch (error) {
  console.error(message(error));
  process.exit(1);
}
