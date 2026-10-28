import { once } from 'node:events';
import { createServer } from 'node:http';
import { QueryClient, QueryObserver } from '@tanstack/react-query';
export async function server(t, handler) {
  const s = createServer(handler);
  s.listen(0, '127.0.0.1');
  await once(s, 'listening');
  t.after(async () => {
    s.closeAllConnections();
    await new Promise((resolve) => s.close(resolve));
  });
  return 'http://127.0.0.1:' + s.address().port;
}
export function json(res, body, status = 200) {
  res.writeHead(status, { 'Content-Type': 'application/json', 'Cache-Control': 'no-store' });
  res.end(JSON.stringify(body));
}
export function client(t) {
  const c = new QueryClient({ defaultOptions: { queries: { retry: 3, retryDelay: 1 } } });
  t.after(() => c.clear());
  return c;
}
export function observe(t, c, options) {
  const o = new QueryObserver(c, options);
  const stop = o.subscribe(() => {});
  t.after(stop);
  return o;
}
export function waitFor(o, predicate) {
  if (predicate(o.getCurrentResult())) return Promise.resolve(o.getCurrentResult());
  return new Promise((resolve, reject) => {
    let stop = () => {};
    const timer = setTimeout(() => {
      stop();
      reject(new Error('listing query timeout'));
    }, 4000);
    stop = o.subscribe((result) => {
      if (predicate(result)) {
        clearTimeout(timer);
        stop();
        resolve(result);
      }
    });
  });
}
export const tick = () => new Promise((resolve) => setImmediate(resolve));
