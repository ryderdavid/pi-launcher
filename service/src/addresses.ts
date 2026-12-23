/** The web addresses in a text, all written the same way. */
export function addresses(text: string): string[] {
  const out = new Set<string>();
  for (const [found] of text.matchAll(/https?:\/\/[^\s<>"'`|\\^{}]+/gi))
    try {
      const url = new URL(found.replace(/[).,;:!?\]]+$/, ""));
      url.hash = "";
      out.add(url.href);
    } catch {}
  return [...out];
}
