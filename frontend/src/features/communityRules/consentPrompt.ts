type Handler = (sessionVersion: number) => Promise<boolean>;
let handler: Handler | null = null;
export function registerRulesConsentPrompt(next: Handler) {
  handler = next;
  return () => {
    if (handler === next) handler = null;
  };
}
export async function promptRulesConsent(sessionVersion: number): Promise<boolean> {
  return handler ? handler(sessionVersion) : false;
}
