# Functions

Numbers: min, max (of values or of one list), clamp(x, low, high), lerp(a, b, share), round(x, digits), floor, ceil, abs, sign, sqrt, pow, sin, cos, tan, asin, acos, atan2 (all in radians), rad, deg, num(text), int. `pi` is 3.14.
Text: str, len, trim, upper, lower, capitalize, split(text, by), join(list, by), replace(text, from, to), sub(text, from, to), pad(text, width), startsWith, endsWith, contains, lines, words, match(text, pattern), matchAll(text, pattern), enc (for an address), toBase64, fromBase64, parseJson, toJson.
A pattern with groups gives the groups: `match("x=10", "x=(\\d+)")[0]`.

Times are seconds: fmtTime(t, "EEE HHmm", zone), parseTime(text, pattern, zone), fmtAgo(t, now) gives "5m" or "2h", fmtDuration(seconds) gives "2h 5m".
For people: fixed(x, 1), fmtNum(1234.5, 1) gives 1,234.5, fmtNum(12345, {compact: true}) gives 12k, fmtBytes(n).

Lists: map, filter, find, any, all, count, sum, avg, sort, sortBy(list, x => x.name), reverse, take, drop, first, last, indexOf, unique, chunk(list, size), flatten, range(n) or range(from, to, step), reduce(list, (sum, x) => sum + x, 0), scan, groupBy(list, x => x.kind).
Records: keys, values, entries (each with key and value), get(record, "name", otherwise), set, remove, merge.
Chance: random() only in onTap or a state's first value. hash(x) gives the same number from 0 to 1 each time, shuffle(list, seed) the same order.
Colours: rgb(r, g, b), hsl(h, s, l), alpha(colour, 0.5), mix(a, b, share), linear, radial.

A list holds at most 1000 items. One update should stay under 20,000 steps, where each item of a list counts.
