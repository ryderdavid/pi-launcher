// Logs hold ids, states, counts and durations. Never prompts, model output, arguments or keys.
// The type below is the guard: a value is a number, a boolean, or a short word without spaces.
export type LogFields = Record<string, string | number | boolean | null | undefined>;
export type Log = (event: string, fields?: LogFields) => void;

const SAFE = /^[\w.:/@+-]{0,80}$/;

export function createLog(write: (line: string) => void = (line) => void process.stdout.write(line)): Log {
  return (event, fields = {}) => {
    const safe: LogFields = {};
    for (const [key, value] of Object.entries(fields)) {
      if (value === undefined) continue;
      safe[key] = typeof value === "string" && !SAFE.test(value) ? "(left out)" : value;
    }
    write(`${JSON.stringify({ at: new Date().toISOString(), event, ...safe })}\n`);
  };
}
