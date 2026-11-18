/** Owns a single editor/thumbnail lifetime. A → B → A cannot revive the first A request. */
export class PhotoEditorScope {
  private key = '';
  private generation = 0;
  private controllers = new Set<AbortController>();
  private urls = new Set<string>();
  enter(key: string) {
    if (this.key !== key) {
      this.close();
      this.key = key;
    }
  }
  begin() {
    const generation = this.generation,
      key = this.key,
      controller = new AbortController();
    this.controllers.add(controller);
    if (!key) controller.abort();
    const current = () =>
      this.generation === generation && this.key === key && !controller.signal.aborted;
    return {
      signal: controller.signal,
      accept: (callback: () => void) => {
        if (!current()) return false;
        callback();
        return true;
      },
      urlFor: (blob: Blob) => {
        if (!current()) return null;
        const url = URL.createObjectURL(blob);
        this.urls.add(url);
        return url;
      },
      finish: () => this.controllers.delete(controller),
    };
  }
  close() {
    this.generation++;
    this.key = '';
    for (const controller of this.controllers) controller.abort();
    this.controllers.clear();
    for (const url of this.urls) URL.revokeObjectURL(url);
    this.urls.clear();
  }
}
