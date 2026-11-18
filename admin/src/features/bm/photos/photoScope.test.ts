import { describe, expect, it, vi } from 'vitest';
import { PhotoEditorScope } from './photoScope';
describe('photo editor lifetime', () => {
  it('cannot start the next queued operation after the editor has unmounted', () => {
    const scope = new PhotoEditorScope();
    scope.enter('A');
    scope.close();
    const next = scope.begin();
    expect(next.signal.aborted).toBe(true);
    expect(
      next.accept(() => {
        throw new Error('stale update');
      }),
    ).toBe(false);
  });
  it('aborts A and ignores its late result after A → B → A', () => {
    const scope = new PhotoEditorScope();
    scope.enter('A');
    const old = scope.begin();
    const oldCallback = vi.fn();
    scope.enter('B');
    expect(old.signal.aborted).toBe(true);
    scope.enter('A');
    expect(old.accept(oldCallback)).toBe(false);
    expect(oldCallback).not.toHaveBeenCalled();
    const current = scope.begin(),
      callback = vi.fn();
    expect(current.accept(callback)).toBe(true);
    expect(callback).toHaveBeenCalledOnce();
    scope.close();
  });
  it('revokes owned preview URLs and refuses to allocate one for a stale response', () => {
    const revoke = vi.spyOn(URL, 'revokeObjectURL');
    const scope = new PhotoEditorScope();
    scope.enter('A');
    const lease = scope.begin();
    const url = lease.urlFor(new Blob(['image'], { type: 'image/png' }));
    expect(url).toBeTruthy();
    lease.finish();
    scope.enter('B');
    expect(revoke).toHaveBeenCalledWith(url);
    expect(lease.urlFor(new Blob(['late']))).toBeNull();
    scope.close();
    expect(revoke).toHaveBeenCalledTimes(1);
    revoke.mockRestore();
  });
});
